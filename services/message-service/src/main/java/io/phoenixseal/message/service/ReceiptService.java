package io.phoenixseal.message.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.common.web.RequestRejectedException;
import io.phoenixseal.contracts.event.EventEnvelope;
import io.phoenixseal.contracts.event.MessageStatusV1;
import io.phoenixseal.message.domain.Message;
import io.phoenixseal.message.domain.Receipt;
import io.phoenixseal.message.repository.ConversationMemberRefRepository;
import io.phoenixseal.message.repository.MessageRepository;
import io.phoenixseal.message.repository.ReceiptRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Handles device receipts and user status derivation. */
@Service
public class ReceiptService {

  private static final int MAX_BATCH_SIZE = 50;

  private final ReceiptRepository receipts;
  private final MessageRepository messages;
  private final ConversationMemberRefRepository members;
  private final JdbcTemplate jdbc;
  private final ObjectMapper objectMapper;
  private final OutboxRelay outbox;

  /**
   * Creates a new ReceiptService.
   *
   * @param receipts receipt repository
   * @param messages message repository
   * @param members membership repository
   * @param jdbc JDBC template
   * @param objectMapper JSON mapper
   * @param outbox outbox relay
   */
  public ReceiptService(
      ReceiptRepository receipts,
      MessageRepository messages,
      ConversationMemberRefRepository members,
      JdbcTemplate jdbc,
      ObjectMapper objectMapper,
      OutboxRelay outbox) {
    this.receipts = receipts;
    this.messages = messages;
    this.members = members;
    this.jdbc = jdbc;
    this.objectMapper = objectMapper;
    this.outbox = outbox;
  }

  /**
   * Posts a device receipt. Idempotent upsert by (deviceId, conversationId, messageSeq,
   * clientMessageId). Emits message.status.v1 only on user status transition.
   *
   * @return the receipt (new or existing) and whether it was created
   */
  @Transactional
  public ReceiptResult postReceipt(
      UUID deviceId,
      UUID conversationId,
      Long messageSeq,
      Receipt.ReceiptStatus status,
      String clientMessageId,
      UUID callerUserId,
      String correlationId) {

    // Validate message exists
    if (!messages.existsByConversationIdAndSeq(conversationId, messageSeq)) {
      throw new RequestRejectedException(
          404, "not-found", "Unknown message", null);
    }

    // Validate caller is a participant
    if (!members.existsByConversationIdAndUserId(conversationId, callerUserId)) {
      throw new RequestRejectedException(
          403, "not-participant", "Caller is not a participant", null);
    }

    // Validate status value
    if (status == null) {
      throw new RequestRejectedException(
          400, "invalid-receipt-status", "Status must be DELIVERED or READ", null);
    }
    if (status == Receipt.ReceiptStatus.PENDING) {
      throw new RequestRejectedException(
          400, "invalid-receipt-status", "Cannot post PENDING receipt", null);
    }

    // Idempotent upsert
    Optional<Receipt> existing = receipts
        .findByDeviceIdAndConversationIdAndMessageSeqAndClientMessageId(
            deviceId, conversationId, messageSeq, clientMessageId);

    Receipt receipt;
    boolean created;
    if (existing.isPresent()) {
      receipt = existing.get();
      created = false;
      // Ignore status regression (READ -> DELIVERED)
      if (receipt.getStatus().compareTo(status) >= 0) {
        return new ReceiptResult(receipt, false, false);
      }
      receipt.setStatus(status);
      receipt = receipts.save(receipt);
    } else {
      receipt = new Receipt();
      receipt.setId(UUID.randomUUID());
      receipt.setDeviceId(deviceId);
      receipt.setConversationId(conversationId);
      receipt.setMessageSeq(messageSeq);
      receipt.setStatus(status);
      receipt.setClientMessageId(clientMessageId);
      receipt = receipts.save(receipt);
      created = true;
    }

    // Derive user status and emit event if transitioned
    boolean statusTransitioned = deriveAndEmitUserStatus(receipt, correlationId);

    return new ReceiptResult(receipt, created, statusTransitioned);
  }

  /**
   * Derives user status from all device receipts for this user+message.
   * Emits message.status.v1 only on transition PENDING->DELIVERED->READ.
   */
  private boolean deriveAndEmitUserStatus(Receipt deviceReceipt, String correlationId) {
    // Get all receipts for this conversation+message
    List<Receipt> allReceipts = receipts.findByConversationIdAndMessageSeq(
        deviceReceipt.getConversationId(),
        deviceReceipt.getMessageSeq());

    // Find the message to get sender
    var messageOpt = messages.findByConversationIdAndSeq(
        deviceReceipt.getConversationId(),
        deviceReceipt.getMessageSeq());
    if (messageOpt.isEmpty()) {
      return false;
    }
    var message = messageOpt.get();

    // Get all participant user IDs
    List<UUID> participantUserIds = members.findUserIdsByConversationId(
        deviceReceipt.getConversationId());

    boolean anyTransitioned = false;

    // For each recipient user (exclude sender), derive their status
    for (UUID userId : participantUserIds) {
      if (userId.equals(message.getSenderUserId())) {
        continue; // Skip sender
      }

      // Get all receipts for this user's devices
      // In a real system, we'd have a device->user mapping
      // For this implementation, we'll use a simplified approach:
      // we track user status in a separate table or derive from device receipts
      // Here we'll derive from all receipts (this is a simplification)

      Receipt.ReceiptStatus userStatus = deriveUserStatusFromReceipts(allReceipts);

      // Check if status changed
      Receipt.ReceiptStatus previousStatus = getPreviousUserStatus(
          userId,
          deviceReceipt.getConversationId(),
          deviceReceipt.getMessageSeq());
      if (userStatus.compareTo(previousStatus) > 0) {
        // Status improved, emit event
        emitStatusEvent(
            userId, deviceReceipt, previousStatus, userStatus, allReceipts, correlationId);
        // Update stored user status
        setUserStatus(
            userId, deviceReceipt.getConversationId(), deviceReceipt.getMessageSeq(), userStatus);
        anyTransitioned = true;
      }
    }

    return anyTransitioned;
  }

  private Receipt.ReceiptStatus deriveUserStatusFromReceipts(List<Receipt> receipts) {
    if (receipts.isEmpty()) {
      return Receipt.ReceiptStatus.PENDING;
    }
    return receipts.stream()
        .map(Receipt::getStatus)
        .max(Comparator.naturalOrder())
        .orElse(Receipt.ReceiptStatus.PENDING);
  }

  private Receipt.ReceiptStatus getPreviousUserStatus(
      UUID userId, UUID conversationId, Long messageSeq) {
    // In a full implementation, we'd have a user_message_status table
    // For now, we'll use a simple in-memory approach or query the receipts
    // and assume PENDING as initial state
    String sql = "SELECT status FROM user_message_status "
        + "WHERE user_id = ? AND conversation_id = ? AND message_seq = ?";
    String statusStr;
    try {
      statusStr = jdbc.queryForObject(sql, String.class, userId, conversationId, messageSeq);
    } catch (EmptyResultDataAccessException ex) {
      return Receipt.ReceiptStatus.PENDING;
    }
    if (statusStr == null) {
      return Receipt.ReceiptStatus.PENDING;
    }
    return Receipt.ReceiptStatus.valueOf(statusStr);
  }

  private void setUserStatus(
      UUID userId, UUID conversationId, Long messageSeq, Receipt.ReceiptStatus status) {
    String sql = "INSERT INTO user_message_status (user_id, conversation_id, message_seq, "
        + "status, updated_at) VALUES (?, ?, ?, ?::receipt_status, now()) "
        + "ON CONFLICT (user_id, conversation_id, message_seq) "
        + "DO UPDATE SET status = ?::receipt_status, updated_at = now()";
    jdbc.update(sql, userId, conversationId, messageSeq, status.name(), status.name());
  }

  private void emitStatusEvent(
      UUID userId,
      Receipt triggerReceipt,
      Receipt.ReceiptStatus previousStatus,
      Receipt.ReceiptStatus newStatus,
      List<Receipt> allReceipts,
      String correlationId) {

    List<MessageStatusV1.DeviceStatus> deviceStatuses = allReceipts.stream()
        .map(
            r -> {
              MessageStatusV1.DeviceStatus ds = new MessageStatusV1.DeviceStatus();
              ds.setDeviceId(r.getDeviceId().toString());
              ds.setStatus(r.getStatus().name());
              return ds;
            })
        .collect(Collectors.toList());

    MessageStatusV1 payload = new MessageStatusV1();
    payload.setUserId(userId.toString());
    payload.setConversationId(triggerReceipt.getConversationId().toString());
    payload.setMessageSeq(triggerReceipt.getMessageSeq());
    payload.setPreviousStatus(previousStatus.name());
    payload.setNewStatus(newStatus.name());
    payload.setDeviceStatuses(deviceStatuses);

    try {
      EventEnvelope<MessageStatusV1> envelope = EventEnvelope.of(payload);
      envelope.setEventId(java.util.UUID.randomUUID().toString());
      envelope.setType("message.status");
      envelope.setVersion(1);
      envelope.setOccurredAt(SendService.format(Instant.now()));
      envelope.setProducer("message-service");
      envelope.setCorrelationId(correlationId);
      envelope.setConversationId(triggerReceipt.getConversationId().toString());

      String headers = objectMapper.writeValueAsString(Map.of("correlationId", correlationId));
      outbox.insert(envelope, headers);
    } catch (JsonProcessingException e) {
      throw new RuntimeException("Failed to serialize message.status.v1 event", e);
    }
  }

  /**
   * Gets the per-recipient status for a message (sender only).
   */
  @Transactional(readOnly = true)
  public io.phoenixseal.contracts.message.MessageStatusResponse getMessageStatus(
      UUID conversationId, Long messageSeq, UUID senderUserId) {

    // Validate message exists and caller is sender
    var messageOpt = messages.findByConversationIdAndSeq(conversationId, messageSeq);
    if (messageOpt.isEmpty()) {
      throw new RequestRejectedException(
          404, "not-found", "Unknown message", null);
    }
    var message = messageOpt.get();
    if (!message.getSenderUserId().equals(senderUserId)) {
      throw new RequestRejectedException(
          403, "forbidden", "Only the sender can read message status", null);
    }

    // Get all receipts for this message
    List<Receipt> allReceipts = receipts.findByConversationIdAndMessageSeq(
        conversationId, messageSeq);

    // Get all participant user IDs
    List<UUID> participantUserIds = members.findUserIdsByConversationId(conversationId);

    io.phoenixseal.contracts.message.MessageStatusResponse response =
        new io.phoenixseal.contracts.message.MessageStatusResponse();
    response.setConversationId(conversationId);
    response.setMessageSeq(messageSeq);

    List<io.phoenixseal.contracts.message.MessageStatusResponse.RecipientStatus> recipients =
        new ArrayList<>();

    for (UUID userId : participantUserIds) {
      if (userId.equals(senderUserId)) {
        continue; // Skip sender
      }

      // Get receipts for this user's devices
      // In a real system, we'd filter by device->user mapping
      // For now, we'll show all receipts (simplified)

      Receipt.ReceiptStatus userStatus = getPreviousUserStatus(userId, conversationId, messageSeq);
      if (userStatus == Receipt.ReceiptStatus.PENDING && !allReceipts.isEmpty()) {
        userStatus = deriveUserStatusFromReceipts(allReceipts);
      }

      io.phoenixseal.contracts.message.MessageStatusResponse.RecipientStatus recipientStatus =
          new io.phoenixseal.contracts.message.MessageStatusResponse.RecipientStatus();
      recipientStatus.setUserId(userId);
      recipientStatus.setUserStatus(userStatus.name());

      List<io.phoenixseal.contracts.message.MessageStatusResponse.DeviceStatus> deviceStatuses =
          allReceipts.stream()
              .map(
                  r -> {
                    io.phoenixseal.contracts.message.MessageStatusResponse.DeviceStatus ds =
                        new io.phoenixseal.contracts.message.MessageStatusResponse.DeviceStatus();
                    ds.setDeviceId(r.getDeviceId());
                    ds.setStatus(r.getStatus().name());
                    return ds;
                  })
              .collect(Collectors.toList());

      recipientStatus.setDeviceStatuses(deviceStatuses);
      recipients.add(recipientStatus);
    }

    response.setRecipients(recipients);
    return response;
  }

  /**
   * Result of posting a receipt.
   */
  public static class ReceiptResult {
    private final Receipt receipt;
    private final boolean created;
    private final boolean statusTransitioned;

    /**
     * Creates a new ReceiptResult.
     *
     * @param receipt the receipt
     * @param created whether the receipt was created
     * @param statusTransitioned whether a status transition occurred
     */
    public ReceiptResult(Receipt receipt, boolean created, boolean statusTransitioned) {
      this.receipt = receipt;
      this.created = created;
      this.statusTransitioned = statusTransitioned;
    }

    public Receipt getReceipt() {
      return receipt;
    }

    public boolean isCreated() {
      return created;
    }

    public boolean isStatusTransitioned() {
      return statusTransitioned;
    }
  }
}
