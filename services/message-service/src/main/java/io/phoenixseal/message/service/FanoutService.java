package io.phoenixseal.message.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.contracts.event.EventEnvelope;
import io.phoenixseal.contracts.event.FanoutResumedV1;
import io.phoenixseal.contracts.event.MessageCreatedV1;
import io.phoenixseal.message.domain.Receipt;
import io.phoenixseal.message.repository.ConversationMemberRefRepository;
import io.phoenixseal.message.repository.ReceiptRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Fanout worker: creates initial PENDING receipts for all recipients on message.created.v1. */
@Service
@Slf4j
public class FanoutService {

  private final ReceiptRepository receipts;
  private final ConversationMemberRefRepository members;
  private final JdbcTemplate jdbc;
  private final ObjectMapper objectMapper;
  private final OutboxRelay outbox;

  /**
   * Creates a new FanoutService.
   *
   * @param receipts receipt repository
   * @param members conversation member repository
   * @param jdbc JDBC template
   * @param objectMapper JSON mapper
   * @param outbox outbox relay for emitting fanout.resumed.v1 events
   */
  public FanoutService(
      ReceiptRepository receipts,
      ConversationMemberRefRepository members,
      JdbcTemplate jdbc,
      ObjectMapper objectMapper,
      OutboxRelay outbox) {
    this.receipts = receipts;
    this.members = members;
    this.jdbc = jdbc;
    this.objectMapper = objectMapper;
    this.outbox = outbox;
  }

  /**
   * Processes a message.created.v1 event and creates PENDING receipts for all participant devices.
   * Idempotent: re-processing the same event creates no duplicates.
   * Uses checkpoint table for large group fanout resumability.
   */
  @Transactional
  public void processMessageCreated(EventEnvelope<MessageCreatedV1> envelope) {
    MessageCreatedV1 payload = envelope.getPayload();
    UUID conversationId = UUID.fromString(envelope.getConversationId());
    Long messageSeq = payload.getSeq();

    log.info("Starting fanout for message {} in conversation {}", messageSeq, conversationId);

    // Check if fanout already completed
    if (isFanoutCompleted(conversationId, messageSeq)) {
      log.info("Fanout already completed for message {} in conversation {}",
          messageSeq, conversationId);
      return;
    }

    // Get all participant user IDs
    List<UUID> participantUserIds = members.findUserIdsByConversationId(conversationId);

    // Filter out sender
    UUID senderUserId = UUID.fromString(payload.getSenderUserId());
    participantUserIds = participantUserIds.stream()
        .filter(id -> !id.equals(senderUserId))
        .collect(Collectors.toList());

    // Resume detection: a checkpoint with a last processed device means a previous run was
    // interrupted. Emit fanout.resumed.v1 so operators can observe the recovery.
    UUID lastProcessedUserId = getCheckpointLastUserId(conversationId, messageSeq);
    String correlationId = envelope.getCorrelationId();

    if (lastProcessedUserId != null) {
      log.info("Resuming fanout from checkpoint for message {} in conversation {}",
          messageSeq, conversationId);
      emitFanoutResumedEvent(conversationId, messageSeq, lastProcessedUserId, correlationId);
    }

    // For each participant user, we need their device IDs
    // In a real system, we'd call a device registry service
    // For now, we'll use the recipientDeviceIds from the message.created event
    // which contains all target device IDs

    List<String> recipientDeviceIds = payload.getRecipientDeviceIds();
    if (recipientDeviceIds == null || recipientDeviceIds.isEmpty()) {
      log.warn("No recipient devices in message.created event for message {} in conversation {}",
          messageSeq, conversationId);
      markFanoutCompleted(conversationId, messageSeq);
      return;
    }

    // Process in batches
    int batchSize = 0;
    for (String deviceIdStr : recipientDeviceIds) {
      UUID deviceId = UUID.fromString(deviceIdStr);

      // Idempotent insert: upsert PENDING receipt
      createPendingReceiptIfNotExists(deviceId, conversationId, messageSeq);

      batchSize++;
      if (batchSize >= MAX_BATCH_SIZE) {
        // Update checkpoint
        updateCheckpoint(conversationId, messageSeq, deviceId);
        batchSize = 0;
      }
    }

    // Final checkpoint update
    if (batchSize > 0) {
      // Get the last device ID processed
      UUID lastDeviceId = UUID.fromString(recipientDeviceIds.get(recipientDeviceIds.size() - 1));
      updateCheckpoint(conversationId, messageSeq, lastDeviceId);
    }

    // Mark fanout as completed
    markFanoutCompleted(conversationId, messageSeq);

    log.info("Completed fanout for message {} in conversation {}: {} receipts created",
        messageSeq, conversationId, recipientDeviceIds.size());
  }

  private void emitFanoutResumedEvent(
      UUID conversationId, Long messageSeq, UUID lastProcessedDeviceId, String correlationId) {
    FanoutResumedV1 payload = new FanoutResumedV1();
    payload.setConversationId(conversationId.toString());
    payload.setMessageSeq(messageSeq);
    payload.setLastProcessedDeviceId(lastProcessedDeviceId.toString());
    payload.setResumedAt(Instant.now().toString());

    EventEnvelope<FanoutResumedV1> envelope = EventEnvelope.of(payload);
    envelope.setEventId(UUID.randomUUID().toString());
    envelope.setType("fanout.resumed");
    envelope.setVersion(1);
    envelope.setOccurredAt(Instant.now().toString());
    envelope.setProducer("message-service");
    envelope.setCorrelationId(correlationId);
    envelope.setConversationId(conversationId.toString());

    try {
      String headers = objectMapper.writeValueAsString(Map.of("correlationId", correlationId));
      outbox.insert(envelope, headers);
    } catch (JsonProcessingException e) {
      throw new RuntimeException("Failed to serialize fanout.resumed.v1 event", e);
    }
  }

  private void createPendingReceiptIfNotExists(
      UUID deviceId, UUID conversationId, Long messageSeq) {
    // Check if receipt already exists for this device+conversation+messageSeq
    Optional<Receipt> existing = receipts
        .findByDeviceIdAndConversationIdAndMessageSeq(deviceId, conversationId, messageSeq);

    if (existing.isPresent()) {
      return; // Already exists, idempotent
    }

    Receipt receipt = new Receipt();
    receipt.setId(UUID.randomUUID());
    receipt.setDeviceId(deviceId);
    receipt.setConversationId(conversationId);
    receipt.setMessageSeq(messageSeq);
    receipt.setStatus(Receipt.ReceiptStatus.PENDING);
    receipt.setClientMessageId("fanout-" + deviceId + "-" + messageSeq);
    receipts.save(receipt);
  }

  private boolean isFanoutCompleted(UUID conversationId, Long messageSeq) {
    String sql =
        "SELECT completed FROM fanout_checkpoints "
            + "WHERE conversation_id = ? AND message_seq = ?";
    try {
      Boolean completed = jdbc.queryForObject(sql, Boolean.class, conversationId, messageSeq);
      return Boolean.TRUE.equals(completed);
    } catch (org.springframework.dao.EmptyResultDataAccessException ex) {
      return false;
    }
  }

  private UUID getCheckpointLastUserId(UUID conversationId, Long messageSeq) {
    String sql =
        "SELECT last_processed_device_id FROM fanout_checkpoints "
            + "WHERE conversation_id = ? AND message_seq = ?";
    try {
      return jdbc.queryForObject(sql, UUID.class, conversationId, messageSeq);
    } catch (org.springframework.dao.EmptyResultDataAccessException ex) {
      return null;
    }
  }

  private void updateCheckpoint(UUID conversationId, Long messageSeq, UUID lastDeviceId) {
    String sql =
        "INSERT INTO fanout_checkpoints (conversation_id, message_seq, last_processed_device_id) "
            + "VALUES (?, ?, ?) ON CONFLICT (conversation_id, message_seq) "
            + "DO UPDATE SET last_processed_device_id = ?";
    jdbc.update(sql, conversationId, messageSeq, lastDeviceId, lastDeviceId);
  }

  private void markFanoutCompleted(UUID conversationId, Long messageSeq) {
    String sql =
        "INSERT INTO fanout_checkpoints (conversation_id, message_seq, completed, completed_at) "
            + "VALUES (?, ?, true, now()) ON CONFLICT (conversation_id, message_seq) "
            + "DO UPDATE SET completed = true, completed_at = now()";
    jdbc.update(sql, conversationId, messageSeq);
  }

  private static final int MAX_BATCH_SIZE = 50;
}
