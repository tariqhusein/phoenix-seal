package io.phoenixseal.message.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.contracts.event.EventEnvelope;
import io.phoenixseal.contracts.event.MessageCreatedV1;
import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.support.Acknowledgment;

class MessageCreatedListenerTest {

  private FanoutService fanoutService;
  private ObjectMapper objectMapper;
  private MessageCreatedListener listener;

  private static final UUID CONVERSATION_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000001");
  private static final UUID SENDER_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000022");
  private static final Long MESSAGE_SEQ = 42L;
  private static final String MESSAGE_ID = "00000000-0000-4000-8000-000000000033";

  @BeforeEach
  void setUp() {
    fanoutService = mock(FanoutService.class);
    objectMapper = new ObjectMapper();
    listener = new MessageCreatedListener(fanoutService, objectMapper);
  }

  private EventEnvelope<MessageCreatedV1> createEnvelope() {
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
    payload.setRecipientDeviceIds(List.of(
        UUID.randomUUID().toString(),
        UUID.randomUUID().toString()));
    envelope.setPayload(payload);

    return envelope;
  }

  @Test
  void onMessageCreated_validEvent_callsFanoutAndAcknowledges() throws Exception {
    EventEnvelope<MessageCreatedV1> envelope = createEnvelope();
    String payload = objectMapper.writeValueAsString(envelope);

    Acknowledgment ack = mock(Acknowledgment.class);

    java.lang.reflect.Method method = MessageCreatedListener.class
        .getDeclaredMethod("onMessageCreated", String.class, String.class, String.class,
            Integer.class, String.class, Acknowledgment.class);
    method.setAccessible(true);
    method.invoke(listener, payload, MESSAGE_ID, "message.created", 1, "corr-123", ack);

    ArgumentCaptor<EventEnvelope<MessageCreatedV1>> captor =
        ArgumentCaptor.forClass(EventEnvelope.class);
    verify(fanoutService).processMessageCreated(captor.capture());
    assertThat(captor.getValue().getPayload().getSeq()).isEqualTo(MESSAGE_SEQ);
    verify(ack).acknowledge();
  }

  @Test
  void onMessageCreated_nullPayload_acksAndSkips() throws Exception {
    // Empty payload that will result in null after deserialization
    String payload = "{}";

    Acknowledgment ack = mock(Acknowledgment.class);

    java.lang.reflect.Method method = MessageCreatedListener.class
        .getDeclaredMethod("onMessageCreated", String.class, String.class, String.class,
            Integer.class, String.class, Acknowledgment.class);
    method.setAccessible(true);
    method.invoke(listener, payload, MESSAGE_ID, "message.created", 1, "corr-123", ack);

    verify(fanoutService, org.mockito.Mockito.never()).processMessageCreated(any());
    verify(ack).acknowledge();
  }

  @Test
  void onMessageCreated_wrongType_acksAndSkips() throws Exception {
    EventEnvelope<MessageCreatedV1> envelope = createEnvelope();
    envelope.setType("wrong.type");
    String payload = objectMapper.writeValueAsString(envelope);

    Acknowledgment ack = mock(Acknowledgment.class);

    java.lang.reflect.Method method = MessageCreatedListener.class
        .getDeclaredMethod("onMessageCreated", String.class, String.class, String.class,
            Integer.class, String.class, Acknowledgment.class);
    method.setAccessible(true);
    method.invoke(listener, payload, MESSAGE_ID, "wrong.type", 1, "corr-123", ack);

    verify(fanoutService, org.mockito.Mockito.never()).processMessageCreated(any());
    verify(ack).acknowledge();
  }

  @Test
  void onMessageCreated_wrongVersion_acksAndSkips() throws Exception {
    EventEnvelope<MessageCreatedV1> envelope = createEnvelope();
    envelope.setVersion(2);
    String payload = objectMapper.writeValueAsString(envelope);

    Acknowledgment ack = mock(Acknowledgment.class);

    java.lang.reflect.Method method = MessageCreatedListener.class
        .getDeclaredMethod("onMessageCreated", String.class, String.class, String.class,
            Integer.class, String.class, Acknowledgment.class);
    method.setAccessible(true);
    method.invoke(listener, payload, MESSAGE_ID, "message.created", 2, "corr-123", ack);

    verify(fanoutService, org.mockito.Mockito.never()).processMessageCreated(any());
    verify(ack).acknowledge();
  }

  @Test
  @SuppressWarnings("unchecked")
  void onMessageCreated_fanoutThrows_rethrowsAndDoesNotAck() throws Exception {
    EventEnvelope<MessageCreatedV1> envelope = createEnvelope();
    String payload = objectMapper.writeValueAsString(envelope);

    Acknowledgment ack = mock(Acknowledgment.class);
    RuntimeException fanoutEx = new RuntimeException("Fanout failed");

    java.lang.reflect.Method method = MessageCreatedListener.class
        .getDeclaredMethod("onMessageCreated", String.class, String.class, String.class,
            Integer.class, String.class, Acknowledgment.class);
    method.setAccessible(true);

    doThrow(fanoutEx).when(fanoutService).processMessageCreated(any());

    assertThatThrownBy(() ->
        method.invoke(listener, payload, MESSAGE_ID, "message.created", 1, "corr-123", ack))
        .isInstanceOf(InvocationTargetException.class)
        .hasCauseInstanceOf(RuntimeException.class);

    verify(ack, org.mockito.Mockito.never()).acknowledge();
  }
}