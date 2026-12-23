package io.phoenixseal.message.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.common.web.RequestRejectedException;
import io.phoenixseal.contracts.event.EventEnvelope;
import io.phoenixseal.contracts.event.MessageStatusV1;
import io.phoenixseal.contracts.message.MessageStatusResponse;
import io.phoenixseal.message.client.UserServiceClient;
import io.phoenixseal.message.domain.Message;
import io.phoenixseal.message.domain.Receipt;
import io.phoenixseal.message.repository.ConversationMemberRefRepository;
import io.phoenixseal.message.repository.MessageRepository;
import io.phoenixseal.message.repository.ReceiptRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Handles device receipts and per-recipient user status derivation.
 */
@Service
public class ReceiptService {

  private final ReceiptRepository receipts;
  private final MessageRepository messages;
  private final ConversationMemberRefRepository members;
  private final JdbcTemplate jdbc;
  private final ObjectMapper objectMapper;
  private final OutboxRelay outbox;
  private final UserServiceClient userServiceClient;

  /**
   * Creates a new ReceiptService.
   *
   * @param receipts receipt repository
   * @param messages message repository
   * @param members membership repository
   * @param jdbc JDBC template
   * @param objectMapper JSON mapper
   * @param outbox outbox relay
   * @param userServiceClient internal user-service client used to resolve device ownership and
   *     contact status
   */
  public ReceiptService(
      ReceiptRepository receipts,
      MessageRepository messages,
      ConversationMemberRefRepository members,
      JdbcTemplate jdbc,
      ObjectMapper objectMapper,
      OutboxRelay outbox,
      UserServiceClient userServiceClient) {
    this.receipts = receipts;
    this.messages = messages;
    this.members = members;
    this.jdbc = jdbc;
    this.objectMapper = objectMapper;
    this.outbox = outbox;
    this.userServiceClient = userServiceClient;
  }

  /**
   * Posts a device receipt. Idempotent upsert by (deviceId, conversationId, messageSeq), reusing
   * the fanout PENDING row when present. Emits message.status.v1 only on a user status transition.
   *
   * @return the receipt (new or existing) and whether it was created or transitioned status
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

    if (!messages.existsByConversationIdAndSeq(conversationId, messageSeq)) {
      throw new RequestRejectedException(404, "not-found", "Unknown message", null);
    }

    if (!members.existsByConversationIdAndUserId(conversationId, callerUserId)) {
      throw new RequestRejectedException(
          403, "not-participant", "Caller is not a participant", null);
    }

    if (status == null) {
      throw new RequestRejectedException(
          400, "invalid-receipt-status", "Status must be DELIVERED or READ", null);
    }
    if (status == Receipt.ReceiptStatus.PENDING) {
      throw new RequestRejectedException(
          400, "invalid-receipt-status", "Cannot post PENDING receipt", null);
    }

    Optional<UUID> deviceOwner = userServiceClient.findDeviceOwner(deviceId);
    if (deviceOwner.isEmpty() || !deviceOwner.get().equals(callerUserId)) {
      throw new RequestRejectedException(
          403, "device-not-owned", "Device does not belong to the authenticated user", null);
    }

    Optional<Receipt> existingOpt =
        receipts.findByDeviceIdAndConversationIdAndMessageSeq(deviceId, conversationId, messageSeq);

    Receipt receipt;
    boolean created;
    if (existingOpt.isPresent()) {
      receipt = existingOpt.get();
      created = false;
      // Ignore same-status replays and regressions (READ -> DELIVERED) with no save or event.
      if (receipt.getStatus().compareTo(status) >= 0) {
        return new ReceiptResult(receipt, false, false);
      }
      receipt.setStatus(status);
      receipt.setClientMessageId(clientMessageId);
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

    boolean statusTransitioned = deriveAndEmitUserStatus(receipt, callerUserId, correlationId);
    return new ReceiptResult(receipt, created, statusTransitioned);
  }

  /**
   * Derives each recipient's status from only that recipient's device receipts. Emits
   * message.status.v1 for each recipient whose status advances (PENDING -> DELIVERED -> READ).
   * Blocked recipients are excluded. Status never falls below the persisted user status.
   */
  private boolean deriveAndEmitUserStatus(
      Receipt triggerReceipt, UUID triggerUserId, String correlationId) {
    Optional<Message> messageOpt =
        messages.findByConversationIdAndSeq(
            triggerReceipt.getConversationId(), triggerReceipt.getMessageSeq());
    if (messageOpt.isEmpty()) {
      return false;
    }
    Message message = messageOpt.get();

    List<Receipt> allReceipts =
        receipts.findByConversationIdAndMessageSeq(
            triggerReceipt.getConversationId(), triggerReceipt.getMessageSeq());
    Map<UUID, List<Receipt>> receiptsByUser =
        groupByOwner(allReceipts, triggerReceipt.getDeviceId(), triggerUserId);

    List<UUID> participantUserIds =
        members.findUserIdsByConversationId(triggerReceipt.getConversationId());
    boolean anyTransitioned = false;

    for (UUID userId : participantUserIds) {
      if (userId.equals(message.getSenderUserId())) {
        continue;
      }

      // Exclude blocked recipients (in either direction)
      Optional<String> blockFromSender =
          userServiceClient.getContactStatus(message.getSenderUserId(), userId);
      Optional<String> blockFromUser =
          userServiceClient.getContactStatus(userId, message.getSenderUserId());
      if (blockFromSender.isPresent() && "BLOCKED".equals(blockFromSender.get())) {
        continue;
      }
      if (blockFromUser.isPresent() && "BLOCKED".equals(blockFromUser.get())) {
        continue;
      }

      List<Receipt> userReceipts = receiptsByUser.getOrDefault(userId, List.of());
      Receipt.ReceiptStatus derivedUserStatus = deriveUserStatusFromReceipts(userReceipts);
      Receipt.ReceiptStatus previousUserStatus =
          getPreviousUserStatus(
              userId, triggerReceipt.getConversationId(), triggerReceipt.getMessageSeq());
      // Never report a status lower than the last persisted one
      Receipt.ReceiptStatus userStatus =
          previousUserStatus.compareTo(derivedUserStatus) >= 0
              ? previousUserStatus
              : derivedUserStatus;

      if (userStatus.compareTo(previousUserStatus) > 0) {
        emitStatusEvent(
            userId,
            triggerReceipt,
            previousUserStatus,
            userStatus,
            userReceipts,
            correlationId);
        setUserStatus(
            userId,
            triggerReceipt.getConversationId(),
            triggerReceipt.getMessageSeq(),
            userStatus);
        anyTransitioned = true;
      }
    }
    return anyTransitioned;
  }

  /**
   * Maps every receipt to its owning recipient. The triggering device is attributed to the
   * authenticated caller; other devices are resolved through user-service's internal endpoint.
   * Devices that cannot be resolved are left out rather than mixing recipients.
   */
  private Map<UUID, List<Receipt>> groupByOwner(
      List<Receipt> allReceipts, UUID triggerDeviceId, UUID triggerUserId) {
    Map<UUID, UUID> deviceOwners = new HashMap<>();
    if (triggerDeviceId != null && triggerUserId != null) {
      deviceOwners.put(triggerDeviceId, triggerUserId);
    }
    for (Receipt receipt : allReceipts) {
      UUID deviceId = receipt.getDeviceId();
      if (deviceId == null || deviceOwners.containsKey(deviceId)) {
        continue;
      }
      userServiceClient
          .findDeviceOwner(deviceId)
          .ifPresent(owner -> deviceOwners.put(deviceId, owner));
    }

    Map<UUID, List<Receipt>> byUser = new LinkedHashMap<>();
    for (Receipt receipt : allReceipts) {
      UUID owner = deviceOwners.get(receipt.getDeviceId());
      if (owner == null) {
        continue;
      }
      byUser.computeIfAbsent(owner, ignored -> new ArrayList<>()).add(receipt);
    }
    return byUser;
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
    String sql =
        "SELECT status FROM user_message_status "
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
    String sql =
        "INSERT INTO user_message_status (user_id, conversation_id, message_seq, "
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
      List<Receipt> userReceipts,
      String correlationId) {

    List<MessageStatusV1.DeviceStatus> deviceStatuses = userReceipts.stream()
        .sorted(Comparator.comparing(r -> r.getDeviceId().toString()))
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
    payload.setTriggeringDeviceId(triggerReceipt.getDeviceId().toString());
    payload.setConversationId(triggerReceipt.getConversationId().toString());
    payload.setMessageSeq(triggerReceipt.getMessageSeq());
    payload.setPreviousStatus(previousStatus.name());
    payload.setNewStatus(newStatus.name());
    payload.setDeviceStatuses(deviceStatuses);

    try {
      EventEnvelope<MessageStatusV1> envelope = EventEnvelope.of(payload);
      envelope.setEventId(UUID.randomUUID().toString());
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

  /** Gets the per-recipient status for a message (sender only). */
  @Transactional(readOnly = true)
  public MessageStatusResponse getMessageStatus(
      UUID conversationId, Long messageSeq, UUID senderUserId) {

    var messageOpt = messages.findByConversationIdAndSeq(conversationId, messageSeq);
    if (messageOpt.isEmpty()) {
      throw new RequestRejectedException(404, "not-found", "Unknown message", null);
    }
    var message = messageOpt.get();
    if (!message.getSenderUserId().equals(senderUserId)) {
      throw new RequestRejectedException(
          403, "forbidden", "Only the sender can read message status", null);
    }

    List<Receipt> allReceipts =
        receipts.findByConversationIdAndMessageSeq(conversationId, messageSeq);
    Map<UUID, List<Receipt>> receiptsByUser = groupByOwner(allReceipts, null, null);

    List<UUID> participantUserIds = members.findUserIdsByConversationId(conversationId);

    MessageStatusResponse response = new MessageStatusResponse();
    response.setConversationId(conversationId);
    response.setMessageSeq(messageSeq);

    List<MessageStatusResponse.RecipientStatus> recipients = new ArrayList<>();
    for (UUID userId : participantUserIds) {
      if (userId.equals(senderUserId)) {
        continue;
      }

      // Exclude blocked recipients (in either direction)
      Optional<String> blockFromSender = userServiceClient.getContactStatus(senderUserId, userId);
      Optional<String> blockFromUser = userServiceClient.getContactStatus(userId, senderUserId);
      if (blockFromSender.isPresent() && "BLOCKED".equals(blockFromSender.get())) {
        continue;
      }
      if (blockFromUser.isPresent() && "BLOCKED".equals(blockFromUser.get())) {
        continue;
      }

      List<Receipt> userReceipts = receiptsByUser.getOrDefault(userId, List.of());
      Receipt.ReceiptStatus derivedUserStatus = deriveUserStatusFromReceipts(userReceipts);
      Receipt.ReceiptStatus persistedUserStatus =
          getPreviousUserStatus(userId, conversationId, messageSeq);
      // Never report a status lower than the persisted one
      Receipt.ReceiptStatus userStatus =
          persistedUserStatus.compareTo(derivedUserStatus) >= 0
              ? persistedUserStatus
              : derivedUserStatus;

      MessageStatusResponse.RecipientStatus recipientStatus =
          new MessageStatusResponse.RecipientStatus();
      recipientStatus.setUserId(userId);
      recipientStatus.setUserStatus(userStatus.name());

      List<MessageStatusResponse.DeviceStatus> deviceStatuses = userReceipts.stream()
          .sorted(Comparator.comparing(Receipt::getDeviceId))
          .map(
              r -> {
                MessageStatusResponse.DeviceStatus ds = new MessageStatusResponse.DeviceStatus();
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

  /** Result of posting a receipt. */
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