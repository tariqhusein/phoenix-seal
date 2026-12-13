package io.phoenixseal.message.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.kafka.support.Acknowledgment;

class ConversationRetentionListenerTest {

  private JdbcTemplate jdbc;
  private ConversationRetentionListener listener;

  private static final UUID CONVERSATION_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000001");

  @BeforeEach
  void setUp() {
    jdbc = mock(JdbcTemplate.class);
    listener = new ConversationRetentionListener(jdbc, new ObjectMapper());
  }

  @Test
  void onRetentionUpdated_timeBasedWithTypeAndRetentionType_projectsTtl() throws Exception {
    Acknowledgment ack = mock(Acknowledgment.class);
    String payload =
        envelopeJson(
            "conversation.retention.updated",
            "{\"conversationId\":\""
                + CONVERSATION_ID
                + "\",\"retentionPolicy\":{\"type\":\"TIME_BASED\","
                + "\"retentionType\":\"TIME_BASED\",\"ttlDays\":7}}");

    listener.onRetentionUpdated(payload, "evt-1", "corr-1", ack);

    PreparedStatement statement = captureStatement();
    verify(statement).setObject(1, CONVERSATION_ID);
    verify(statement).setString(2, "TIME_BASED");
    verify(statement).setInt(3, 7);
    verify(statement).setNull(4, Types.INTEGER);
    verify(statement).setTimestamp(5, Timestamp.from(Instant.parse("2026-12-13T02:00:00Z")));
    verify(ack).acknowledge();
  }

  @Test
  void onConversationCreated_defaultWithTypoField_projectsDefault() throws Exception {
    Acknowledgment ack = mock(Acknowledgment.class);
    String payload =
        envelopeJson(
            "conversation.created",
            "{\"conversationId\":\""
                + CONVERSATION_ID
                + "\",\"type\":\"ONE_TO_ONE\",\"participants\":[],\"createdBy\":null,"
                + "\"retentionPolicy\":{\"type\":\"DEFAULT\",\"retentioType\":\"DEFAULT\"}}");

    listener.onConversationCreated(payload, "evt-2", "corr-1", ack);

    PreparedStatement statement = captureStatement();
    verify(statement).setString(2, "DEFAULT");
    verify(statement).setNull(3, Types.INTEGER);
    verify(statement).setNull(4, Types.INTEGER);
    verify(ack).acknowledge();
  }

  @Test
  void onRetentionUpdated_messageCountWithOnlyRetentionType_projectsMaxMessages() throws Exception {
    Acknowledgment ack = mock(Acknowledgment.class);
    String payload =
        envelopeJson(
            "conversation.retention.updated",
            "{\"conversationId\":\""
                + CONVERSATION_ID
                + "\",\"retentionPolicy\":{\"retentionType\":\"MESSAGE_COUNT\","
                + "\"maxMessages\":50}}");

    listener.onRetentionUpdated(payload, "evt-3", "corr-1", ack);

    PreparedStatement statement = captureStatement();
    verify(statement).setString(2, "MESSAGE_COUNT");
    verify(statement).setNull(3, Types.INTEGER);
    verify(statement).setInt(4, 50);
    verify(ack).acknowledge();
  }

  @Test
  void onRetentionUpdated_keepForever_isStoredVerbatimWithNoDeletionParameters()
      throws Exception {
    Acknowledgment ack = mock(Acknowledgment.class);
    String payload =
        envelopeJson(
            "conversation.retention.updated",
            "{\"conversationId\":\""
                + CONVERSATION_ID
                + "\",\"retentionPolicy\":{\"type\":\"KEEP_FOREVER\"}}");

    listener.onRetentionUpdated(payload, "evt-4", "corr-1", ack);

    PreparedStatement statement = captureStatement();
    verify(statement).setString(2, "KEEP_FOREVER");
    verify(statement).setNull(3, Types.INTEGER);
    verify(statement).setNull(4, Types.INTEGER);
  }

  @Test
  void onRetentionUpdated_missingPolicy_projectsDefault() throws Exception {
    Acknowledgment ack = mock(Acknowledgment.class);
    String payload =
        envelopeJson(
            "conversation.retention.updated",
            "{\"conversationId\":\"" + CONVERSATION_ID + "\"}");

    listener.onRetentionUpdated(payload, "evt-5", "corr-1", ack);

    PreparedStatement statement = captureStatement();
    verify(statement).setString(2, "DEFAULT");
    verify(ack).acknowledge();
  }

  @Test
  void onRetentionUpdated_wrongType_acksAndSkips() {
    Acknowledgment ack = mock(Acknowledgment.class);
    String payload =
        envelopeJson(
            "conversation.updated",
            "{\"conversationId\":\"" + CONVERSATION_ID + "\"}");

    listener.onRetentionUpdated(payload, "evt-6", "corr-1", ack);

    verify(jdbc, never()).update(any(PreparedStatementCreator.class));
    verify(ack).acknowledge();
  }

  @Test
  void onConversationCreated_missingPayload_acksAndSkips() {
    Acknowledgment ack = mock(Acknowledgment.class);

    listener.onConversationCreated("{}", "evt-7", "corr-1", ack);

    verify(jdbc, never()).update(any(PreparedStatementCreator.class));
    verify(ack).acknowledge();
  }

  @Test
  void onRetentionUpdated_unusablePayloadConversationId_fallsBackToEnvelopeId() throws Exception {
    Acknowledgment ack = mock(Acknowledgment.class);
    String payload =
        envelopeJson(
            "conversation.retention.updated",
            "{\"conversationId\":\"not-a-uuid\","
                + "\"retentionPolicy\":{\"type\":\"TIME_BASED\",\"ttlDays\":7}}");

    listener.onRetentionUpdated(payload, "evt-8", "corr-1", ack);

    PreparedStatement statement = captureStatement();
    verify(statement).setObject(1, CONVERSATION_ID);
    verify(statement).setString(2, "TIME_BASED");
    verify(ack).acknowledge();
  }

  @Test
  void onRetentionUpdated_bothConversationIdsUnusable_acksAndSkips() {
    Acknowledgment ack = mock(Acknowledgment.class);
    String payload =
        "{\"eventId\":\"evt-8b\",\"type\":\"conversation.retention.updated\",\"version\":1,"
            + "\"occurredAt\":\"2026-12-13T02:00:00Z\",\"producer\":\"conversation-service\","
            + "\"conversationId\":\"also-not-a-uuid\","
            + "\"payload\":{\"conversationId\":\"not-a-uuid\","
            + "\"retentionPolicy\":{\"type\":\"TIME_BASED\",\"ttlDays\":7}}}";

    listener.onRetentionUpdated(payload, "evt-8b", "corr-1", ack);

    verify(jdbc, never()).update(any(PreparedStatementCreator.class));
    verify(ack).acknowledge();
  }

  @Test
  void onRetentionUpdated_missingVersion_acksAndSkipsWithoutUnboxing() {
    Acknowledgment ack = mock(Acknowledgment.class);
    String payload =
        "{\"eventId\":\"evt-8c\",\"type\":\"conversation.retention.updated\","
            + "\"occurredAt\":\"2026-12-13T02:00:00Z\",\"producer\":\"conversation-service\","
            + "\"conversationId\":\""
            + CONVERSATION_ID
            + "\",\"payload\":{\"conversationId\":\""
            + CONVERSATION_ID
            + "\",\"retentionPolicy\":{\"type\":\"TIME_BASED\",\"ttlDays\":7}}}";

    listener.onRetentionUpdated(payload, "evt-8c", "corr-1", ack);

    verify(jdbc, never()).update(any(PreparedStatementCreator.class));
    verify(ack).acknowledge();
  }

  @Test
  void onRetentionUpdated_malformedJson_acksAndSkipsWithoutThrowing() {
    Acknowledgment ack = mock(Acknowledgment.class);

    listener.onRetentionUpdated("{not-json", "evt-8d", "corr-1", ack);

    verify(jdbc, never()).update(any(PreparedStatementCreator.class));
    verify(ack).acknowledge();
  }

  @Test
  void onRetentionUpdated_databaseFailure_rethrowsAndDoesNotAck() {
    Acknowledgment ack = mock(Acknowledgment.class);
    doThrow(new RuntimeException("db down"))
        .when(jdbc)
        .update(any(PreparedStatementCreator.class));
    String payload =
        envelopeJson(
            "conversation.retention.updated",
            "{\"conversationId\":\""
                + CONVERSATION_ID
                + "\",\"retentionPolicy\":{\"type\":\"TIME_BASED\",\"ttlDays\":7}}");

    assertThatThrownBy(() -> listener.onRetentionUpdated(payload, "evt-9", "corr-1", ack))
        .isInstanceOf(RuntimeException.class);

    verify(ack, never()).acknowledge();
  }

  @Test
  void effectiveType_resolvesFieldsInPriorityOrder() throws Exception {
    var mapper = new ObjectMapper();
    var policy =
        mapper.readValue(
            "{\"retentionType\":\"time_based\",\"retentioType\":\"DEFAULT\",\"ttlDays\":3}",
            ConversationRetentionEvent.RetentionPolicy.class);

    assertThat(policy.effectiveType()).isEqualTo("TIME_BASED");
  }

  private PreparedStatement captureStatement() throws Exception {
    ArgumentCaptor<PreparedStatementCreator> captor =
        ArgumentCaptor.forClass(PreparedStatementCreator.class);
    verify(jdbc).update(captor.capture());
    Connection connection = mock(Connection.class);
    PreparedStatement statement = mock(PreparedStatement.class);
    when(connection.prepareStatement(anyString())).thenReturn(statement);
    captor.getValue().createPreparedStatement(connection);
    return statement;
  }

  private String envelopeJson(String type, String payloadJson) {
    return "{\"eventId\":\"evt-1\",\"type\":\""
        + type
        + "\",\"version\":1,\"occurredAt\":\"2026-12-13T02:00:00Z\","
        + "\"producer\":\"conversation-service\",\"correlationId\":\"corr-1\","
        + "\"conversationId\":\""
        + CONVERSATION_ID
        + "\",\"payload\":"
        + payloadJson
        + "}";
  }

  @Test
  void onRetentionUpdated_nullAck_stillProjects() {
    String payload =
        envelopeJson(
            "conversation.retention.updated",
            "{\"conversationId\":\""
                + CONVERSATION_ID
                + "\",\"retentionPolicy\":{\"type\":\"TIME_BASED\",\"ttlDays\":1}}");

    listener.onRetentionUpdated(payload, "evt-10", "corr-1", null);

    verify(jdbc).update(any(PreparedStatementCreator.class));
  }
}
