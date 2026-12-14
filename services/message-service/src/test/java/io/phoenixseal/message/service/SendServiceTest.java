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
import io.phoenixseal.contracts.message.Envelope;
import io.phoenixseal.contracts.message.SendMessageRequest;
import io.phoenixseal.contracts.problem.ProblemField;
import io.phoenixseal.message.repository.ConversationMemberRefRepository;
import io.phoenixseal.message.repository.ConversationRefRepository;
import io.phoenixseal.message.repository.ConversationRetentionPolicyRepository;
import io.phoenixseal.message.repository.ConversationSequencesRepository;
import io.phoenixseal.message.repository.MessageRepository;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.support.KeyHolder;

class SendServiceTest {

  private ConversationRefRepository conversations;
  private ConversationMemberRefRepository members;
  private ConversationSequencesRepository sequences;
  private MessageRepository messages;
  private ConversationRetentionPolicyRepository retentionPolicies;
  private JdbcTemplate jdbc;
  private ObjectMapper objectMapper;
  private IdempotencyHandler idempotency;
  private SendService service;

  private static final UUID CONVERSATION_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000001");
  private static final UUID USER_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000011");
  private static final UUID DEVICE_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000111");
  private static final String CORRELATION_ID = "0123456789abcdef0123456789abcdef";

  @BeforeEach
  void setUp() {
    conversations = mock(ConversationRefRepository.class);
    members = mock(ConversationMemberRefRepository.class);
    sequences = mock(ConversationSequencesRepository.class);
    messages = mock(MessageRepository.class);
    retentionPolicies = mock(ConversationRetentionPolicyRepository.class);
    jdbc = mock(JdbcTemplate.class);
    objectMapper = new ObjectMapper();
    idempotency = mock(IdempotencyHandler.class);
    service = new SendService(
        conversations, members, sequences, messages, retentionPolicies, jdbc, objectMapper,
        idempotency);

    // Default mock for successful database insert
    when(jdbc.update(any(PreparedStatementCreator.class), any(KeyHolder.class)))
        .thenReturn(1);
    when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
  }

  @Test
  void sendUnknownConversationReturns404() {
    when(conversations.existsById(CONVERSATION_ID)).thenReturn(false);

    assertThatThrownBy(() -> service.send(validRequest(), USER_ID, DEVICE_ID, CORRELATION_ID))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(404);
  }

  @Test
  void sendNonMemberReturns403() {
    when(conversations.existsById(CONVERSATION_ID)).thenReturn(true);
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(false);

    assertThatThrownBy(() -> service.send(validRequest(), USER_ID, DEVICE_ID, CORRELATION_ID))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(403);
  }

  @Test
  void sendNullSeqReturns404() {
    when(conversations.existsById(CONVERSATION_ID)).thenReturn(true);
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(sequences.incrementSeq(CONVERSATION_ID)).thenReturn(null);

    assertThatThrownBy(() -> service.send(validRequest(), USER_ID, DEVICE_ID, CORRELATION_ID))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(404);
  }

  @Test
  void sendValidationErrorsAreReturned() {
    when(conversations.existsById(CONVERSATION_ID)).thenReturn(true);
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(sequences.incrementSeq(CONVERSATION_ID)).thenReturn(1L);

    SendMessageRequest request = validRequest();
    request.setConversationId(null);

    assertThatThrownBy(() -> service.send(request, USER_ID, DEVICE_ID, CORRELATION_ID))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void sendMissingContentTypeReturns400() {
    when(conversations.existsById(CONVERSATION_ID)).thenReturn(true);
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(sequences.incrementSeq(CONVERSATION_ID)).thenReturn(1L);

    SendMessageRequest request = validRequest();
    request.setContentType(null);

    assertThatThrownBy(() -> service.send(request, USER_ID, DEVICE_ID, CORRELATION_ID))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void sendInvalidClientMessageIdReturns400() {
    when(conversations.existsById(CONVERSATION_ID)).thenReturn(true);
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(sequences.incrementSeq(CONVERSATION_ID)).thenReturn(1L);

    SendMessageRequest request = validRequest();
    request.setClientMessageId("bad id!");

    assertThatThrownBy(() -> service.send(request, USER_ID, DEVICE_ID, CORRELATION_ID))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void sendEmptyEnvelopesReturns400() {
    when(conversations.existsById(CONVERSATION_ID)).thenReturn(true);
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(sequences.incrementSeq(CONVERSATION_ID)).thenReturn(1L);

    SendMessageRequest request = validRequest();
    request.setEnvelopes(new ArrayList<>());

    assertThatThrownBy(() -> service.send(request, USER_ID, DEVICE_ID, CORRELATION_ID))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void sendTooManyEnvelopesReturns400() {
    when(conversations.existsById(CONVERSATION_ID)).thenReturn(true);
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(sequences.incrementSeq(CONVERSATION_ID)).thenReturn(1L);

    SendMessageRequest request = validRequest();
    List<Envelope> envelopes = new ArrayList<>();
    for (int i = 0; i < 101; i++) {
      Envelope env = new Envelope();
      env.setRecipientDeviceId(UUID.randomUUID());
      env.setCiphertext(Base64.getEncoder().encodeToString("ct".getBytes(StandardCharsets.UTF_8)));
      env.setKeyMetadata(Map.of("scheme", "signal-v1"));
      envelopes.add(env);
    }
    request.setEnvelopes(envelopes);

    assertThatThrownBy(() -> service.send(request, USER_ID, DEVICE_ID, CORRELATION_ID))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void sendEnvelopeMissingRecipientDeviceIdReturns400() {
    when(conversations.existsById(CONVERSATION_ID)).thenReturn(true);
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(sequences.incrementSeq(CONVERSATION_ID)).thenReturn(1L);

    SendMessageRequest request = validRequest();
    request.getEnvelopes().get(0).setRecipientDeviceId(null);

    assertThatThrownBy(() -> service.send(request, USER_ID, DEVICE_ID, CORRELATION_ID))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void sendEnvelopeMissingCiphertextReturns400() {
    when(conversations.existsById(CONVERSATION_ID)).thenReturn(true);
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(sequences.incrementSeq(CONVERSATION_ID)).thenReturn(1L);

    SendMessageRequest request = validRequest();
    request.getEnvelopes().get(0).setCiphertext(null);

    assertThatThrownBy(() -> service.send(request, USER_ID, DEVICE_ID, CORRELATION_ID))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void sendEnvelopeInvalidBase64CiphertextReturns400() {
    when(conversations.existsById(CONVERSATION_ID)).thenReturn(true);
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(sequences.incrementSeq(CONVERSATION_ID)).thenReturn(1L);

    SendMessageRequest request = validRequest();
    request.getEnvelopes().get(0).setCiphertext("not-base64!");

    assertThatThrownBy(() -> service.send(request, USER_ID, DEVICE_ID, CORRELATION_ID))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void sendEnvelopeEmptyCiphertextReturns400() {
    when(conversations.existsById(CONVERSATION_ID)).thenReturn(true);
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(sequences.incrementSeq(CONVERSATION_ID)).thenReturn(1L);

    SendMessageRequest request = validRequest();
    request.getEnvelopes().get(0).setCiphertext(Base64.getEncoder().encodeToString(new byte[0]));

    assertThatThrownBy(() -> service.send(request, USER_ID, DEVICE_ID, CORRELATION_ID))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void sendEnvelopeOversizedCiphertextReturns400() {
    when(conversations.existsById(CONVERSATION_ID)).thenReturn(true);
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(sequences.incrementSeq(CONVERSATION_ID)).thenReturn(1L);

    SendMessageRequest request = validRequest();
    request.getEnvelopes()
        .get(0)
        .setCiphertext(Base64.getEncoder().encodeToString(new byte[16385]));

    assertThatThrownBy(() -> service.send(request, USER_ID, DEVICE_ID, CORRELATION_ID))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void sendEnvelopeMissingKeyMetadataReturns400() {
    when(conversations.existsById(CONVERSATION_ID)).thenReturn(true);
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(sequences.incrementSeq(CONVERSATION_ID)).thenReturn(1L);

    SendMessageRequest request = validRequest();
    request.getEnvelopes().get(0).setKeyMetadata(null);

    assertThatThrownBy(() -> service.send(request, USER_ID, DEVICE_ID, CORRELATION_ID))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void sendEnvelopeKeyMetadataNotObjectReturns400() {
    when(conversations.existsById(CONVERSATION_ID)).thenReturn(true);
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(sequences.incrementSeq(CONVERSATION_ID)).thenReturn(1L);

    SendMessageRequest request = validRequest();
    request.getEnvelopes().get(0).setKeyMetadata(Map.of("not-a-map", "value"));

    assertThatThrownBy(() -> service.send(request, USER_ID, DEVICE_ID, CORRELATION_ID))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void sendEnvelopeKeyMetadataMissingSchemeReturns400() {
    when(conversations.existsById(CONVERSATION_ID)).thenReturn(true);
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(sequences.incrementSeq(CONVERSATION_ID)).thenReturn(1L);

    SendMessageRequest request = validRequest();
    request.getEnvelopes().get(0).setKeyMetadata(Map.of());

    assertThatThrownBy(() -> service.send(request, USER_ID, DEVICE_ID, CORRELATION_ID))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void sendEnvelopeKeyMetadataWrongSchemeReturns400() {
    when(conversations.existsById(CONVERSATION_ID)).thenReturn(true);
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(sequences.incrementSeq(CONVERSATION_ID)).thenReturn(1L);

    SendMessageRequest request = validRequest();
    request.getEnvelopes().get(0).setKeyMetadata(Map.of("scheme", "other"));

    assertThatThrownBy(() -> service.send(request, USER_ID, DEVICE_ID, CORRELATION_ID))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  @Test
  void sendEnvelopeKeyMetadataTooLargeReturns400() {
    when(conversations.existsById(CONVERSATION_ID)).thenReturn(true);
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(sequences.incrementSeq(CONVERSATION_ID)).thenReturn(1L);

    SendMessageRequest request = validRequest();
    StringBuilder largeValue = new StringBuilder();
    for (int i = 0; i < 2000; i++) {
      largeValue.append("x");
    }
    request.getEnvelopes()
        .get(0)
        .setKeyMetadata(Map.of("scheme", "signal-v1", "data", largeValue.toString()));

    assertThatThrownBy(() -> service.send(request, USER_ID, DEVICE_ID, CORRELATION_ID))
        .isInstanceOf(RequestRejectedException.class)
        .extracting("status")
        .isEqualTo(400);
  }

  private SendMessageRequest validRequest() {
    SendMessageRequest request = new SendMessageRequest();
    request.setConversationId(CONVERSATION_ID);
    request.setClientMessageId("msg-1");
    request.setContentType(
        io.phoenixseal.contracts.message.SendMessageRequest.ContentType.CIPHERTEXT);
    Envelope envelope = new Envelope();
    envelope.setRecipientDeviceId(
        UUID.fromString("00000000-0000-4000-8000-000000000211"));
    envelope.setCiphertext(
        Base64.getEncoder().encodeToString("ciphertext-bytes".getBytes(StandardCharsets.UTF_8)));
    envelope.setKeyMetadata(Map.of("scheme", "signal-v1"));
    request.setEnvelopes(new ArrayList<>(List.of(envelope)));
    return request;
  }
}