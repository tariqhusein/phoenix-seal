package io.phoenixseal.message.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.common.web.RequestRejectedException;
import io.phoenixseal.contracts.event.EventEnvelope;
import io.phoenixseal.message.client.UserServiceClient;
import io.phoenixseal.message.domain.Message;
import io.phoenixseal.message.domain.Receipt;
import io.phoenixseal.message.repository.ConversationMemberRefRepository;
import io.phoenixseal.message.repository.MessageRepository;
import io.phoenixseal.message.repository.ReceiptRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

class ReceiptServiceTest {

  private ReceiptRepository receipts;
  private MessageRepository messages;
  private ConversationMemberRefRepository members;
  private JdbcTemplate jdbc;
  private ObjectMapper objectMapper;
  private OutboxRelay outbox;
  private UserServiceClient userServiceClient;
  private ReceiptService service;

  private static final UUID CONVERSATION_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000001");
  private static final UUID USER_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000011");
  private static final UUID SENDER_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000022");
  private static final UUID DEVICE_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000111");
  private static final UUID OTHER_DEVICE_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000112");
  private static final Long MESSAGE_SEQ = 42L;
  private static final String CLIENT_MESSAGE_ID = "receipt-1";
  private static final String CORRELATION_ID = "0123456789abcdef0123456789abcdef";

  @BeforeEach
  void setUp() {
    receipts = mock(ReceiptRepository.class);
    messages = mock(MessageRepository.class);
    members = mock(ConversationMemberRefRepository.class);
    jdbc = mock(JdbcTemplate.class);
    objectMapper = new ObjectMapper();
    outbox = mock(OutboxRelay.class);
    userServiceClient = mock(UserServiceClient.class);
    service =
        new ReceiptService(
            receipts, messages, members, jdbc, objectMapper, outbox, userServiceClient);

    // Default mocks
    when(messages.existsByConversationIdAndSeq(CONVERSATION_ID, MESSAGE_SEQ)).thenReturn(true);
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(userServiceClient.findDeviceOwner(DEVICE_ID)).thenReturn(Optional.of(USER_ID));
    when(jdbc.queryForObject(anyString(), eq(String.class), any(), any(), any()))
        .thenReturn(null); // No previous user status
    when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
  }

  private Message createMessage() {
    Message msg = new Message();
    msg.setConversationId(CONVERSATION_ID);
    msg.setSeq(MESSAGE_SEQ);
    msg.setSenderUserId(SENDER_ID);
    msg.setSenderDeviceId(DEVICE_ID);
    msg.setClientMessageId("msg-1");
    msg.setContentType("CIPHERTEXT");
    msg.setEnvelopes("[]");
    msg.setRequestHash("hash");
    msg.setCreatedAt(Instant.now());
    return msg;
  }

  private Receipt createReceipt(Receipt.ReceiptStatus status) {
    Receipt r = new Receipt();
    r.setId(UUID.randomUUID());
    r.setDeviceId(DEVICE_ID);
    r.setConversationId(CONVERSATION_ID);
    r.setMessageSeq(MESSAGE_SEQ);
    r.setStatus(status);
    r.setClientMessageId(CLIENT_MESSAGE_ID);
    r.setReceivedAt(Instant.now());
    r.setUpdatedAt(Instant.now());
    return r;
  }

  @Test
  void postReceipt_unknownMessage_returns404() {
    when(messages.existsByConversationIdAndSeq(CONVERSATION_ID, MESSAGE_SEQ)).thenReturn(false);

    assertThatThrownBy(() ->
        service.postReceipt(DEVICE_ID, CONVERSATION_ID, MESSAGE_SEQ,
            Receipt.ReceiptStatus.DELIVERED, CLIENT_MESSAGE_ID, USER_ID, CORRELATION_ID))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(404);
  }

  @Test
  void postReceipt_nonParticipant_returns403() {
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(false);

    assertThatThrownBy(() ->
        service.postReceipt(DEVICE_ID, CONVERSATION_ID, MESSAGE_SEQ,
            Receipt.ReceiptStatus.DELIVERED, CLIENT_MESSAGE_ID, USER_ID, CORRELATION_ID))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(403);
  }

  @Test
  void postReceipt_deviceOwnedByAnotherUser_returns403AndCreatesNoReceiptOrEvent() {
    when(userServiceClient.findDeviceOwner(DEVICE_ID)).thenReturn(Optional.of(SENDER_ID));

    assertThatThrownBy(() ->
        service.postReceipt(DEVICE_ID, CONVERSATION_ID, MESSAGE_SEQ,
            Receipt.ReceiptStatus.DELIVERED, CLIENT_MESSAGE_ID, USER_ID, CORRELATION_ID))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(403);
    verify(receipts, never()).save(any(Receipt.class));
    verify(outbox, never()).insert(any(EventEnvelope.class), anyString());
  }

  @Test
  void postReceipt_unknownDevice_returns403() {
    when(userServiceClient.findDeviceOwner(DEVICE_ID)).thenReturn(Optional.empty());

    assertThatThrownBy(() ->
        service.postReceipt(DEVICE_ID, CONVERSATION_ID, MESSAGE_SEQ,
            Receipt.ReceiptStatus.DELIVERED, CLIENT_MESSAGE_ID, USER_ID, CORRELATION_ID))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(403);
    verify(receipts, never()).save(any(Receipt.class));
  }

  @Test
  void postReceipt_nullStatus_returns400() {
    assertThatThrownBy(() ->
        service.postReceipt(DEVICE_ID, CONVERSATION_ID, MESSAGE_SEQ,
            null, CLIENT_MESSAGE_ID, USER_ID, CORRELATION_ID))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void postReceipt_pendingStatus_returns400() {
    assertThatThrownBy(() ->
        service.postReceipt(DEVICE_ID, CONVERSATION_ID, MESSAGE_SEQ,
            Receipt.ReceiptStatus.PENDING, CLIENT_MESSAGE_ID, USER_ID, CORRELATION_ID))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void postReceipt_newReceiptCreated_returnsCreated() {
    when(receipts.findByDeviceIdAndConversationIdAndMessageSeq(
        DEVICE_ID, CONVERSATION_ID, MESSAGE_SEQ))
        .thenReturn(Optional.empty());
    when(receipts.save(any(Receipt.class))).thenAnswer(inv -> inv.getArgument(0));
    when(messages.findByConversationIdAndSeq(CONVERSATION_ID, MESSAGE_SEQ))
        .thenReturn(Optional.of(createMessage()));
    when(members.findUserIdsByConversationId(CONVERSATION_ID))
        .thenReturn(List.of(SENDER_ID, USER_ID));
    when(receipts.findByConversationIdAndMessageSeq(CONVERSATION_ID, MESSAGE_SEQ))
        .thenReturn(new ArrayList<>());

    ReceiptService.ReceiptResult result = service.postReceipt(
        DEVICE_ID, CONVERSATION_ID, MESSAGE_SEQ,
        Receipt.ReceiptStatus.DELIVERED, CLIENT_MESSAGE_ID, USER_ID, CORRELATION_ID);

    assertThat(result.isCreated()).isTrue();
    assertThat(result.getReceipt().getStatus()).isEqualTo(Receipt.ReceiptStatus.DELIVERED);
    assertThat(result.getReceipt().getDeviceId()).isEqualTo(DEVICE_ID);
    assertThat(result.getReceipt().getClientMessageId()).isEqualTo(CLIENT_MESSAGE_ID);
    verify(receipts).save(any(Receipt.class));
  }

  @Test
  void postReceipt_idempotentReplay_returnsExisting() {
    Receipt existing = createReceipt(Receipt.ReceiptStatus.DELIVERED);
    when(receipts.findByDeviceIdAndConversationIdAndMessageSeq(
        DEVICE_ID, CONVERSATION_ID, MESSAGE_SEQ))
        .thenReturn(Optional.of(existing));

    ReceiptService.ReceiptResult result = service.postReceipt(
        DEVICE_ID, CONVERSATION_ID, MESSAGE_SEQ,
        Receipt.ReceiptStatus.DELIVERED, CLIENT_MESSAGE_ID, USER_ID, CORRELATION_ID);

    assertThat(result.isCreated()).isFalse();
    assertThat(result.getReceipt()).isEqualTo(existing);
    verify(receipts, never()).save(any(Receipt.class));
  }

  @Test
  void postReceipt_statusRegression_ignored() {
    Receipt existing = createReceipt(Receipt.ReceiptStatus.READ);
    when(receipts.findByDeviceIdAndConversationIdAndMessageSeq(
        DEVICE_ID, CONVERSATION_ID, MESSAGE_SEQ))
        .thenReturn(Optional.of(existing));

    ReceiptService.ReceiptResult result = service.postReceipt(
        DEVICE_ID, CONVERSATION_ID, MESSAGE_SEQ,
        Receipt.ReceiptStatus.DELIVERED, CLIENT_MESSAGE_ID, USER_ID, CORRELATION_ID);

    assertThat(result.isCreated()).isFalse();
    assertThat(result.getReceipt().getStatus()).isEqualTo(Receipt.ReceiptStatus.READ);
    verify(receipts, never()).save(any(Receipt.class));
  }

  @Test
  void postReceipt_statusUpgrade_updatesAndEmitsEvent() {
    Receipt existing = createReceipt(Receipt.ReceiptStatus.DELIVERED);
    when(receipts.findByDeviceIdAndConversationIdAndMessageSeq(
        DEVICE_ID, CONVERSATION_ID, MESSAGE_SEQ))
        .thenReturn(Optional.of(existing));
    when(receipts.save(any(Receipt.class))).thenAnswer(inv -> inv.getArgument(0));
    when(messages.findByConversationIdAndSeq(CONVERSATION_ID, MESSAGE_SEQ))
        .thenReturn(Optional.of(createMessage()));
    when(members.findUserIdsByConversationId(CONVERSATION_ID))
        .thenReturn(List.of(SENDER_ID, USER_ID));
    when(receipts.findByConversationIdAndMessageSeq(CONVERSATION_ID, MESSAGE_SEQ))
        .thenReturn(List.of(existing));

    ReceiptService.ReceiptResult result = service.postReceipt(
        DEVICE_ID, CONVERSATION_ID, MESSAGE_SEQ,
        Receipt.ReceiptStatus.READ, CLIENT_MESSAGE_ID, USER_ID, CORRELATION_ID);

    assertThat(result.isCreated()).isFalse();
    assertThat(result.getReceipt().getStatus()).isEqualTo(Receipt.ReceiptStatus.READ);
    assertThat(result.isStatusTransitioned()).isTrue();
    verify(receipts).save(any(Receipt.class));
    verify(outbox).insert(any(EventEnvelope.class), anyString());
  }

  @Test
  void postReceipt_sameStatusNoTransition_noEvent() {
    Receipt existing = createReceipt(Receipt.ReceiptStatus.READ);
    when(receipts.findByDeviceIdAndConversationIdAndMessageSeq(
        DEVICE_ID, CONVERSATION_ID, MESSAGE_SEQ))
        .thenReturn(Optional.of(existing));

    ReceiptService.ReceiptResult result = service.postReceipt(
        DEVICE_ID, CONVERSATION_ID, MESSAGE_SEQ,
        Receipt.ReceiptStatus.READ, CLIENT_MESSAGE_ID, USER_ID, CORRELATION_ID);

    assertThat(result.isStatusTransitioned()).isFalse();
    verify(outbox, never()).insert(any(EventEnvelope.class), anyString());
  }

  @Test
  void getMessageStatus_unknownMessage_returns404() {
    when(messages.findByConversationIdAndSeq(CONVERSATION_ID, MESSAGE_SEQ))
        .thenReturn(Optional.empty());

    assertThatThrownBy(() ->
        service.getMessageStatus(CONVERSATION_ID, MESSAGE_SEQ, SENDER_ID))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(404);
  }

  @Test
  void getMessageStatus_nonSender_returns403() {
    when(messages.findByConversationIdAndSeq(CONVERSATION_ID, MESSAGE_SEQ))
        .thenReturn(Optional.of(createMessage()));

    assertThatThrownBy(() ->
        service.getMessageStatus(CONVERSATION_ID, MESSAGE_SEQ, USER_ID))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(403);
  }

  @Test
  void getMessageStatus_sender_returnsRecipientStatuses() {
    Message msg = createMessage();
    when(messages.findByConversationIdAndSeq(CONVERSATION_ID, MESSAGE_SEQ))
        .thenReturn(Optional.of(msg));
    when(members.findUserIdsByConversationId(CONVERSATION_ID))
        .thenReturn(List.of(SENDER_ID, USER_ID, UUID.randomUUID()));
    when(jdbc.queryForObject(anyString(), eq(String.class), any(), any(), any()))
        .thenReturn("DELIVERED"); // Previous user status
    Receipt r1 = createReceipt(Receipt.ReceiptStatus.DELIVERED);
    Receipt r2 = createReceipt(Receipt.ReceiptStatus.READ);
    r2.setDeviceId(OTHER_DEVICE_ID);
    when(receipts.findByConversationIdAndMessageSeq(CONVERSATION_ID, MESSAGE_SEQ))
        .thenReturn(List.of(r1, r2));
    when(userServiceClient.findDeviceOwner(DEVICE_ID)).thenReturn(Optional.of(USER_ID));
    when(userServiceClient.findDeviceOwner(OTHER_DEVICE_ID)).thenReturn(Optional.of(USER_ID));

    io.phoenixseal.contracts.message.MessageStatusResponse response =
        service.getMessageStatus(CONVERSATION_ID, MESSAGE_SEQ, SENDER_ID);

    assertThat(response.getConversationId()).isEqualTo(CONVERSATION_ID);
    assertThat(response.getMessageSeq()).isEqualTo(MESSAGE_SEQ);
    assertThat(response.getRecipients()).hasSize(2); // Two recipients (excluding sender)
    assertThat(response.getRecipients())
        .filteredOn(r -> r.getUserId().equals(USER_ID))
        .singleElement()
        .satisfies(r -> {
          assertThat(r.getUserStatus()).isEqualTo("READ");
          assertThat(r.getDeviceStatuses()).hasSize(2);
        });
  }

  @Test
  void getMessageStatus_unresolvedDeviceOwner_returnsPendingWithoutDeviceStatuses() {
    Message msg = createMessage();
    when(messages.findByConversationIdAndSeq(CONVERSATION_ID, MESSAGE_SEQ))
        .thenReturn(Optional.of(msg));
    when(members.findUserIdsByConversationId(CONVERSATION_ID))
        .thenReturn(List.of(SENDER_ID, USER_ID));
    Receipt receipt = createReceipt(Receipt.ReceiptStatus.DELIVERED);
    when(receipts.findByConversationIdAndMessageSeq(CONVERSATION_ID, MESSAGE_SEQ))
        .thenReturn(List.of(receipt));
    when(userServiceClient.findDeviceOwner(DEVICE_ID)).thenReturn(Optional.empty());

    io.phoenixseal.contracts.message.MessageStatusResponse response =
        service.getMessageStatus(CONVERSATION_ID, MESSAGE_SEQ, SENDER_ID);

    assertThat(response.getRecipients())
        .singleElement()
        .satisfies(r -> {
          assertThat(r.getUserId()).isEqualTo(USER_ID);
          assertThat(r.getUserStatus()).isEqualTo("PENDING");
          assertThat(r.getDeviceStatuses()).isEmpty();
        });
  }

  @Test
  void getMessageStatus_blockedRecipientOmitted() {
    Message msg = createMessage();
    when(messages.findByConversationIdAndSeq(CONVERSATION_ID, MESSAGE_SEQ))
        .thenReturn(Optional.of(msg));
    UUID blockedUserId = UUID.fromString("00000000-0000-4000-8000-000000000033");
    when(members.findUserIdsByConversationId(CONVERSATION_ID))
        .thenReturn(List.of(SENDER_ID, USER_ID, blockedUserId));
    when(receipts.findByConversationIdAndMessageSeq(CONVERSATION_ID, MESSAGE_SEQ))
        .thenReturn(new ArrayList<>());
    // Sender blocks blockedUserId
    when(userServiceClient.getContactStatus(SENDER_ID, blockedUserId))
        .thenReturn(Optional.of("BLOCKED"));
    when(userServiceClient.getContactStatus(blockedUserId, SENDER_ID))
        .thenReturn(Optional.empty());
    when(userServiceClient.getContactStatus(SENDER_ID, USER_ID)).thenReturn(Optional.empty());
    when(userServiceClient.getContactStatus(USER_ID, SENDER_ID)).thenReturn(Optional.empty());

    io.phoenixseal.contracts.message.MessageStatusResponse response =
        service.getMessageStatus(CONVERSATION_ID, MESSAGE_SEQ, SENDER_ID);

    assertThat(response.getRecipients()).hasSize(1);
    assertThat(response.getRecipients()).noneMatch(r -> r.getUserId().equals(blockedUserId));
  }

  @Test
  void getMessageStatus_statusNeverRegressesBelowPersistedStatus() {
    Message msg = createMessage();
    when(messages.findByConversationIdAndSeq(CONVERSATION_ID, MESSAGE_SEQ))
        .thenReturn(Optional.of(msg));
    when(members.findUserIdsByConversationId(CONVERSATION_ID))
        .thenReturn(List.of(SENDER_ID, USER_ID));
    when(receipts.findByConversationIdAndMessageSeq(CONVERSATION_ID, MESSAGE_SEQ))
        .thenReturn(new ArrayList<>());
    // Persisted user status is READ even though no receipts resolve to this user
    when(jdbc.queryForObject(anyString(), eq(String.class), any(), any(), any()))
        .thenReturn("READ");
    when(userServiceClient.getContactStatus(SENDER_ID, USER_ID)).thenReturn(Optional.empty());
    when(userServiceClient.getContactStatus(USER_ID, SENDER_ID)).thenReturn(Optional.empty());

    io.phoenixseal.contracts.message.MessageStatusResponse response =
        service.getMessageStatus(CONVERSATION_ID, MESSAGE_SEQ, SENDER_ID);

    assertThat(response.getRecipients())
        .singleElement()
        .satisfies(r -> {
          assertThat(r.getUserId()).isEqualTo(USER_ID);
          assertThat(r.getUserStatus()).isEqualTo("READ");
          assertThat(r.getDeviceStatuses()).isEmpty();
        });
  }
}
