package io.phoenixseal.message.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.contracts.event.EventEnvelope;
import io.phoenixseal.contracts.event.MessageCreatedV1;
import io.phoenixseal.message.domain.Receipt;
import io.phoenixseal.message.repository.ConversationMemberRefRepository;
import io.phoenixseal.message.repository.ReceiptRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

class FanoutServiceTest {

  private ReceiptRepository receipts;
  private ConversationMemberRefRepository members;
  private JdbcTemplate jdbc;
  private ObjectMapper objectMapper;
  private OutboxRelay outbox;
  private FanoutService service;

  private static final UUID CONVERSATION_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000001");
  private static final UUID SENDER_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000022");
  private static final UUID RECIPIENT_DEVICE_1 =
      UUID.fromString("00000000-0000-4000-8000-000000000111");
  private static final UUID RECIPIENT_DEVICE_2 =
      UUID.fromString("00000000-0000-4000-8000-000000000112");
  private static final Long MESSAGE_SEQ = 42L;
  private static final String MESSAGE_ID = "00000000-0000-4000-8000-000000000033";

  @BeforeEach
  void setUp() {
    receipts = mock(ReceiptRepository.class);
    members = mock(ConversationMemberRefRepository.class);
    jdbc = mock(JdbcTemplate.class);
    objectMapper = new ObjectMapper();
    outbox = mock(OutboxRelay.class);
    service = new FanoutService(receipts, members, jdbc, objectMapper, outbox);

    // Default mocks
    when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(), any()))
        .thenReturn(false); // Fanout not completed
    when(jdbc.queryForObject(anyString(), eq(UUID.class), any(), any()))
        .thenReturn(null); // No checkpoint
    when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
  }

  private EventEnvelope<MessageCreatedV1> createEventEnvelope(List<String> recipientDeviceIds) {
    EventEnvelope<MessageCreatedV1> envelope = new EventEnvelope<>();
    envelope.setEventId(MESSAGE_ID);
    envelope.setType("message.created");
    envelope.setVersion(1);
    envelope.setOccurredAt("2026-12-13T10:15:30.123Z");
    envelope.setProducer("message-service");
    envelope.setCorrelationId("corr-123");
    envelope.setConversationId(CONVERSATION_ID.toString());

    MessageCreatedV1 payload = new MessageCreatedV1();
    payload.setMessageId(MESSAGE_ID);
    payload.setSeq(MESSAGE_SEQ);
    payload.setSenderUserId(SENDER_ID.toString());
    payload.setSenderDeviceId(UUID.randomUUID().toString());
    payload.setClientMessageId("msg-1");
    payload.setContentType("CIPHERTEXT");
    payload.setCreatedAt("2026-12-13T10:15:30.123Z");
    payload.setRecipientDeviceIds(recipientDeviceIds);
    envelope.setPayload(payload);

    return envelope;
  }

  @Test
  void processMessageCreated_fanoutAlreadyCompleted_returnsEarly() {
    when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(), any()))
        .thenReturn(true);

    service.processMessageCreated(createEventEnvelope(List.of(RECIPIENT_DEVICE_1.toString())));

    verify(jdbc, never()).update(anyString(), any(Object[].class));
    verify(receipts, never()).save(any(Receipt.class));
  }

  @Test
  void processMessageCreated_noRecipientDevices_marksCompleted() {
    service.processMessageCreated(createEventEnvelope(new ArrayList<>()));

    verify(jdbc).update(
        eq("INSERT INTO fanout_checkpoints (conversation_id, message_seq, "
            + "completed, completed_at) VALUES (?, ?, true, now()) "
            + "ON CONFLICT (conversation_id, message_seq) "
            + "DO UPDATE SET completed = true, completed_at = now()"),
        eq(CONVERSATION_ID), eq(MESSAGE_SEQ));
    verify(receipts, never()).save(any(Receipt.class));
  }

  @Test
  void processMessageCreated_createsPendingReceiptsForAllDevices() {
    final List<String> deviceIds = List.of(
        RECIPIENT_DEVICE_1.toString(),
        RECIPIENT_DEVICE_2.toString());
    when(receipts.findByDeviceIdAndConversationIdAndMessageSeq(any(), any(), any()))
        .thenReturn(java.util.Optional.empty());
    when(receipts.save(any(Receipt.class))).thenAnswer(inv -> inv.getArgument(0));
    when(members.findUserIdsByConversationId(CONVERSATION_ID))
        .thenReturn(List.of(SENDER_ID, UUID.randomUUID()));

    service.processMessageCreated(createEventEnvelope(deviceIds));

    verify(receipts, org.mockito.Mockito.times(2)).save(any(Receipt.class));
    verify(jdbc).update(
        eq("INSERT INTO fanout_checkpoints (conversation_id, message_seq, "
            + "completed, completed_at) VALUES (?, ?, true, now()) "
            + "ON CONFLICT (conversation_id, message_seq) "
            + "DO UPDATE SET completed = true, completed_at = now()"),
        eq(CONVERSATION_ID), eq(MESSAGE_SEQ));
  }

  @Test
  void processMessageCreated_idempotentOnExistingReceipt() {
    final List<String> deviceIds = List.of(RECIPIENT_DEVICE_1.toString());
    Receipt existing = new Receipt();
    existing.setId(UUID.randomUUID());
    existing.setDeviceId(RECIPIENT_DEVICE_1);
    existing.setConversationId(CONVERSATION_ID);
    existing.setMessageSeq(MESSAGE_SEQ);
    existing.setStatus(Receipt.ReceiptStatus.PENDING);
    existing.setClientMessageId("fanout-existing");

    when(receipts.findByDeviceIdAndConversationIdAndMessageSeq(
        RECIPIENT_DEVICE_1, CONVERSATION_ID, MESSAGE_SEQ))
        .thenReturn(java.util.Optional.of(existing));
    when(members.findUserIdsByConversationId(CONVERSATION_ID))
        .thenReturn(List.of(SENDER_ID, UUID.randomUUID()));

    service.processMessageCreated(createEventEnvelope(deviceIds));

    verify(receipts, never()).save(any(Receipt.class));
    verify(jdbc).update(
        eq("INSERT INTO fanout_checkpoints (conversation_id, message_seq, "
            + "completed, completed_at) VALUES (?, ?, true, now()) "
            + "ON CONFLICT (conversation_id, message_seq) "
            + "DO UPDATE SET completed = true, completed_at = now()"),
        eq(CONVERSATION_ID), eq(MESSAGE_SEQ));
  }

  @Test
  void processMessageCreated_updatesCheckpoint() {
    final List<String> deviceIds = List.of(
        RECIPIENT_DEVICE_1.toString(),
        RECIPIENT_DEVICE_2.toString());
    when(receipts.findByDeviceIdAndConversationIdAndMessageSeq(any(), any(), any()))
        .thenReturn(java.util.Optional.empty());
    when(receipts.save(any(Receipt.class))).thenAnswer(inv -> inv.getArgument(0));
    when(members.findUserIdsByConversationId(CONVERSATION_ID))
        .thenReturn(List.of(SENDER_ID, UUID.randomUUID()));

    service.processMessageCreated(createEventEnvelope(deviceIds));

    // Should update checkpoint after each batch (batch size = 50, so after 2 items it's done)
    // The final checkpoint update happens with the last device ID
    ArgumentCaptor<UUID> lastDeviceCaptor = ArgumentCaptor.forClass(UUID.class);
    verify(jdbc).update(
        eq("INSERT INTO fanout_checkpoints (conversation_id, message_seq, "
            + "last_processed_device_id) VALUES (?, ?, ?) "
            + "ON CONFLICT (conversation_id, message_seq) "
            + "DO UPDATE SET last_processed_device_id = ?"),
        eq(CONVERSATION_ID),
        eq(MESSAGE_SEQ),
        lastDeviceCaptor.capture(),
        lastDeviceCaptor.capture());

    assertThat(lastDeviceCaptor.getAllValues()).contains(RECIPIENT_DEVICE_2);
  }

  @Test
  void processMessageCreated_resumesFromCheckpoint() {
    final List<String> deviceIds = List.of(
        RECIPIENT_DEVICE_1.toString(),
        RECIPIENT_DEVICE_2.toString());
    final UUID checkpointDevice = RECIPIENT_DEVICE_1;

    when(jdbc.queryForObject(
        eq("SELECT last_processed_device_id FROM fanout_checkpoints "
            + "WHERE conversation_id = ? AND message_seq = ?"),
        eq(UUID.class), eq(CONVERSATION_ID), eq(MESSAGE_SEQ)))
        .thenReturn(checkpointDevice);

    // The checkpointed device already has a receipt (idempotent); the other device does not
    when(receipts.findByDeviceIdAndConversationIdAndMessageSeq(
        any(), any(), any()))
        .thenReturn(java.util.Optional.empty());
    when(receipts.findByDeviceIdAndConversationIdAndMessageSeq(
        RECIPIENT_DEVICE_1,
        CONVERSATION_ID,
        MESSAGE_SEQ))
        .thenReturn(java.util.Optional.of(new Receipt()));
    when(receipts.save(any(Receipt.class))).thenAnswer(inv -> inv.getArgument(0));
    when(members.findUserIdsByConversationId(CONVERSATION_ID))
        .thenReturn(List.of(SENDER_ID, UUID.randomUUID()));

    service.processMessageCreated(createEventEnvelope(deviceIds));

    // Should only save for the second device (first already has a receipt)
    verify(receipts, org.mockito.Mockito.times(1)).save(any(Receipt.class));
    // Should emit fanout.resumed.v1 since we resumed from checkpoint
    verify(outbox).insert(any(io.phoenixseal.contracts.event.EventEnvelope.class), anyString());
  }

  @Test
  void processMessageCreated_noCheckpoint_doesNotEmitFanoutResumed() {
    final List<String> deviceIds = List.of(
        RECIPIENT_DEVICE_1.toString(),
        RECIPIENT_DEVICE_2.toString());

    when(receipts.findByDeviceIdAndConversationIdAndMessageSeq(any(), any(), any()))
        .thenReturn(java.util.Optional.empty());
    when(receipts.save(any(Receipt.class))).thenAnswer(inv -> inv.getArgument(0));
    when(members.findUserIdsByConversationId(CONVERSATION_ID))
        .thenReturn(List.of(SENDER_ID, UUID.randomUUID()));

    service.processMessageCreated(createEventEnvelope(deviceIds));

    // Should NOT emit fanout.resumed.v1 when not resuming from checkpoint
    verify(outbox, never()).insert(any(), anyString());
  }
}