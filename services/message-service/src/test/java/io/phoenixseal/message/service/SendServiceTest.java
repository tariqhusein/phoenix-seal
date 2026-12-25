package io.phoenixseal.message.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.common.web.RequestRejectedException;
import io.phoenixseal.contracts.message.Envelope;
import io.phoenixseal.contracts.message.SendMessageRequest;
import io.phoenixseal.contracts.problem.ProblemField;
import io.phoenixseal.message.client.MediaServiceClient;
import io.phoenixseal.message.repository.ConversationMemberRefRepository;
import io.phoenixseal.message.repository.ConversationRefRepository;
import io.phoenixseal.message.repository.ConversationRetentionPolicyRepository;
import io.phoenixseal.message.repository.ConversationSequencesRepository;
import io.phoenixseal.message.repository.MessageRepository;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.support.GeneratedKeyHolder;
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
  private MediaServiceClient mediaClient;
  private SendService service;
  private final List<Object[]> outboxUpdates = new ArrayList<>();

  private static final UUID CONVERSATION_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000001");
  private static final UUID OTHER_CONVERSATION_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000002");
  private static final UUID USER_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000011");
  private static final UUID DEVICE_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000111");
  private static final UUID MEDIA_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000901");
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
    mediaClient = mock(MediaServiceClient.class);
    service = new SendService(
        conversations, members, sequences, messages, retentionPolicies, jdbc, objectMapper,
        idempotency, mediaClient);

    // Default mock for successful database insert with a generated created_at key
    doAnswer(
            invocation -> {
              KeyHolder keyHolder = invocation.getArgument(1);
              if (keyHolder instanceof GeneratedKeyHolder generated) {
                generated
                    .getKeyList()
                    .add(Map.of("created_at", Timestamp.from(Instant.now())));
              }
              return 1;
            })
        .when(jdbc)
        .update(any(PreparedStatementCreator.class), any(KeyHolder.class));
    when(jdbc.update(anyString(), any(Object[].class)))
        .thenAnswer(
            invocation -> {
              outboxUpdates.add((Object[]) invocation.getRawArguments()[1]);
              return 1;
            });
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

  @Test
  void sendMalformedMediaIdReturns400WithMediaIdPointer() {
    when(conversations.existsById(CONVERSATION_ID)).thenReturn(true);
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(sequences.incrementSeq(CONVERSATION_ID)).thenReturn(1L);

    SendMessageRequest request = validRequest();
    request.setMediaId("not-a-uuid");

    assertThatThrownBy(() -> service.send(request, USER_ID, DEVICE_ID, CORRELATION_ID))
        .isInstanceOfSatisfying(
            RequestRejectedException.class,
            rejected -> {
              assertThat(rejected.getStatus()).isEqualTo(400);
              assertThat(rejected.getCode()).isEqualTo("validation-failed");
              assertThat(rejected.getErrors())
                  .extracting(ProblemField::getPointer)
                  .contains("/mediaId");
            });
    verify(mediaClient, never()).findConfirmedMedia(any());
    verify(sequences, never()).incrementSeq(any());
  }

  @Test
  void sendUnknownOrUnconfirmedMediaReturns404() {
    when(conversations.existsById(CONVERSATION_ID)).thenReturn(true);
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(mediaClient.findConfirmedMedia(MEDIA_ID)).thenReturn(Optional.empty());

    SendMessageRequest request = validRequest();
    request.setMediaId(MEDIA_ID.toString());

    assertThatThrownBy(() -> service.send(request, USER_ID, DEVICE_ID, CORRELATION_ID))
        .isInstanceOfSatisfying(
            RequestRejectedException.class,
            rejected -> {
              assertThat(rejected.getStatus()).isEqualTo(404);
              assertThat(rejected.getCode()).isEqualTo("not-found");
            });
    verify(sequences, never()).incrementSeq(any());
  }

  @Test
  void sendMediaFromOtherConversationReturns404() {
    when(conversations.existsById(CONVERSATION_ID)).thenReturn(true);
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(mediaClient.findConfirmedMedia(MEDIA_ID))
        .thenReturn(
            Optional.of(
                new MediaServiceClient.MediaInfo(
                    MEDIA_ID, OTHER_CONVERSATION_ID, USER_ID, 1024L, "CONFIRMED")));

    SendMessageRequest request = validRequest();
    request.setMediaId(MEDIA_ID.toString());

    assertThatThrownBy(() -> service.send(request, USER_ID, DEVICE_ID, CORRELATION_ID))
        .isInstanceOfSatisfying(
            RequestRejectedException.class,
            rejected -> {
              assertThat(rejected.getStatus()).isEqualTo(404);
              assertThat(rejected.getCode()).isEqualTo("not-found");
            });
    verify(sequences, never()).incrementSeq(any());
  }

  @Test
  void sendWhenMediaServiceUnavailableReturns503() {
    when(conversations.existsById(CONVERSATION_ID)).thenReturn(true);
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(mediaClient.findConfirmedMedia(MEDIA_ID))
        .thenThrow(
            new RequestRejectedException(
                503, "service-unavailable", "Media service is unavailable", null));

    SendMessageRequest request = validRequest();
    request.setMediaId(MEDIA_ID.toString());

    assertThatThrownBy(() -> service.send(request, USER_ID, DEVICE_ID, CORRELATION_ID))
        .isInstanceOfSatisfying(
            RequestRejectedException.class,
            rejected -> {
              assertThat(rejected.getStatus()).isEqualTo(503);
              assertThat(rejected.getCode()).isEqualTo("service-unavailable");
            });
    verify(sequences, never()).incrementSeq(any());
  }

  @Test
  void sendConfirmedMediaStoresMediaIdAndPublishesIt() throws Exception {
    when(conversations.existsById(CONVERSATION_ID)).thenReturn(true);
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(mediaClient.findConfirmedMedia(MEDIA_ID))
        .thenReturn(
            Optional.of(
                new MediaServiceClient.MediaInfo(
                    MEDIA_ID, CONVERSATION_ID, USER_ID, 1024L, "CONFIRMED")));
    when(sequences.incrementSeq(CONVERSATION_ID)).thenReturn(1L);

    SendMessageRequest request = validRequest();
    request.setMediaId(MEDIA_ID.toString());

    SendResult result =
        service.send(request, USER_ID, DEVICE_ID, CORRELATION_ID);
    assertThat(result.messageId()).isNotNull();
    verify(mediaClient).findConfirmedMedia(MEDIA_ID);

    ArgumentCaptor<PreparedStatementCreator> creatorCaptor =
        ArgumentCaptor.forClass(PreparedStatementCreator.class);
    verify(jdbc).update(creatorCaptor.capture(), any(KeyHolder.class));
    Connection connection = mock(Connection.class);
    PreparedStatement statement = mock(PreparedStatement.class);
    when(connection.prepareStatement(anyString(), any(String[].class))).thenReturn(statement);
    creatorCaptor.getValue().createPreparedStatement(connection);
    verify(statement).setObject(9, MEDIA_ID);

    assertThat(outboxUpdates).hasSize(1);
    JsonNode envelope = objectMapper.readTree((String) outboxUpdates.get(0)[3]);
    assertThat(envelope.get("payload").get("mediaId").asText()).isEqualTo(MEDIA_ID.toString());
  }

  @Test
  void sendTextMessageOmitsMediaIdAndKeepsCanonicalHashStable() throws Exception {
    when(conversations.existsById(CONVERSATION_ID)).thenReturn(true);
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(mediaClient.findConfirmedMedia(MEDIA_ID))
        .thenReturn(
            Optional.of(
                new MediaServiceClient.MediaInfo(
                    MEDIA_ID, CONVERSATION_ID, USER_ID, 1024L, "CONFIRMED")));
    when(sequences.incrementSeq(CONVERSATION_ID)).thenReturn(1L);

    SendMessageRequest first = validRequest();
    first.setClientMessageId("msg-text-1");
    SendMessageRequest second = validRequest();
    second.setClientMessageId("msg-text-2");
    SendMessageRequest withMedia = validRequest();
    withMedia.setClientMessageId("msg-media-1");
    withMedia.setMediaId(MEDIA_ID.toString());

    service.send(first, USER_ID, DEVICE_ID, CORRELATION_ID);
    service.send(second, USER_ID, DEVICE_ID, CORRELATION_ID);
    service.send(withMedia, USER_ID, DEVICE_ID, CORRELATION_ID);

    ArgumentCaptor<PreparedStatementCreator> creatorCaptor =
        ArgumentCaptor.forClass(PreparedStatementCreator.class);
    verify(jdbc, times(3)).update(creatorCaptor.capture(), any(KeyHolder.class));
    List<String> hashes = new ArrayList<>();
    for (PreparedStatementCreator creator : creatorCaptor.getAllValues()) {
      hashes.add(extractRequestHash(creator));
    }
    assertThat(hashes.get(0)).isEqualTo(hashes.get(1));
    assertThat(hashes.get(2)).isNotEqualTo(hashes.get(0));

    assertThat(outboxUpdates).hasSize(3);
    JsonNode textPayload =
        objectMapper.readTree((String) outboxUpdates.get(0)[3]).get("payload");
    assertThat(textPayload.has("mediaId")).isFalse();
    JsonNode mediaPayload =
        objectMapper.readTree((String) outboxUpdates.get(2)[3]).get("payload");
    assertThat(mediaPayload.get("mediaId").asText()).isEqualTo(MEDIA_ID.toString());
  }

  private static String extractRequestHash(PreparedStatementCreator creator) throws Exception {
    Connection connection = mock(Connection.class);
    PreparedStatement statement = mock(PreparedStatement.class);
    when(connection.prepareStatement(anyString(), any(String[].class))).thenReturn(statement);
    creator.createPreparedStatement(connection);
    ArgumentCaptor<String> hashCaptor = ArgumentCaptor.forClass(String.class);
    verify(statement).setString(eq(10), hashCaptor.capture());
    return hashCaptor.getValue();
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