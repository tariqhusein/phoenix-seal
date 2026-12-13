package io.phoenixseal.message.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.contracts.event.EventEnvelope;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

/**
 * Learns each conversation's current retention policy from conversation-service events and keeps
 * it in the local projection table, so sends snapshot the policy in force without a synchronous
 * call. Topic names are the ones the producer actually publishes (a {@code conversation.} prefix
 * applied to the canonical name); they are configurable for the day the producer is fixed. All
 * Kafka headers are optional because conversation-service publishes header-less records (identity
 * lives in the JSON envelope); requiring {@code eventId} here would stall the projection forever.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ConversationRetentionListener {

  private final JdbcTemplate jdbc;
  private final ObjectMapper objectMapper;

  /**
   * Handles {@code conversation.created} events by projecting the initial retention policy.
   *
   * @param payload the raw event payload
   * @param eventId the event ID
   * @param correlationId optional correlation ID
   * @param ack the acknowledgment for manual commit
   */
  @KafkaListener(
      topics = "${phoenixseal.retention.conversation-created-topic:"
          + "conversation.conversation.created.v1}",
      groupId = "message-service-retention",
      containerFactory = "kafkaListenerContainerFactory")
  public void onConversationCreated(
      String payload,
      @Header(value = "eventId", required = false) String eventId,
      @Header(value = "correlationId", required = false) String correlationId,
      Acknowledgment ack) {
    handle(payload, "conversation.created", eventId, ack);
  }

  /**
   * Handles {@code conversation.retention.updated} events by projecting the new policy. Messages
   * already stored keep the snapshot they were written with, so the change is not retroactive.
   *
   * @param payload the raw event payload
   * @param eventId the event ID
   * @param correlationId optional correlation ID
   * @param ack the acknowledgment for manual commit
   */
  @KafkaListener(
      topics = "${phoenixseal.retention.conversation-retention-updated-topic:"
          + "conversation.conversation.retention.updated.v1}",
      groupId = "message-service-retention",
      containerFactory = "kafkaListenerContainerFactory")
  public void onRetentionUpdated(
      String payload,
      @Header(value = "eventId", required = false) String eventId,
      @Header(value = "correlationId", required = false) String correlationId,
      Acknowledgment ack) {
    handle(payload, "conversation.retention.updated", eventId, ack);
  }

  private void handle(String payload, String expectedType, String eventId, Acknowledgment ack) {
    try {
      EventEnvelope<ConversationRetentionEvent> envelope =
          objectMapper.readValue(
              payload,
              objectMapper
                  .getTypeFactory()
                  .constructParametricType(EventEnvelope.class, ConversationRetentionEvent.class));

      if (envelope == null || envelope.getPayload() == null) {
        log.warn("Invalid {} event: missing payload", expectedType);
        acknowledge(ack);
        return;
      }
      if (!expectedType.equals(envelope.getType())
          || !Integer.valueOf(1).equals(envelope.getVersion())) {
        log.warn(
            "Unexpected event type/version: type={}, version={}",
            envelope.getType(),
            envelope.getVersion());
        acknowledge(ack);
        return;
      }

      UUID conversationId = parseConversationId(envelope);
      if (conversationId == null) {
        log.warn("Invalid {} event: unusable conversationId", expectedType);
        acknowledge(ack);
        return;
      }

      upsertProjection(
          conversationId, envelope.getPayload().getRetentionPolicy(), envelope.getOccurredAt());
      acknowledge(ack);
    } catch (JsonProcessingException e) {
      // A record that cannot be parsed will never parse on redelivery; skip it instead of
      // stalling the partition behind a poison pill.
      log.warn("Dropping unparseable {} event: eventId={}", expectedType, eventId);
      acknowledge(ack);
    } catch (Exception e) {
      log.error("Failed to process {} event: eventId={}", expectedType, eventId, e);
      throw new RuntimeException(e);
    }
  }

  private UUID parseConversationId(EventEnvelope<ConversationRetentionEvent> envelope) {
    UUID fromPayload = parseUuid(envelope.getPayload().getConversationId());
    if (fromPayload != null) {
      return fromPayload;
    }
    return parseUuid(envelope.getConversationId());
  }

  private static UUID parseUuid(String candidate) {
    if (candidate == null || candidate.isBlank()) {
      return null;
    }
    try {
      return UUID.fromString(candidate.trim());
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  private static Instant parseOccurredAt(String occurredAt) {
    if (occurredAt != null && !occurredAt.isBlank()) {
      try {
        return OffsetDateTime.parse(occurredAt.trim()).toInstant();
      } catch (RuntimeException ignored) {
        // Fall through to Instant parsing, then to now
      }
      try {
        return Instant.parse(occurredAt.trim());
      } catch (RuntimeException ignored) {
        // Fall through to now
      }
    }
    return Instant.now();
  }

  private void upsertProjection(
      UUID conversationId,
      ConversationRetentionEvent.RetentionPolicy policy,
      String occurredAt) {
    String type = "DEFAULT";
    Integer ttlDays = null;
    Integer maxMessages = null;
    if (policy != null && policy.effectiveType() != null) {
      type = policy.effectiveType();
      if ("TIME_BASED".equals(type)) {
        ttlDays = policy.getTtlDays();
      } else if ("MESSAGE_COUNT".equals(type)) {
        maxMessages = policy.getMaxMessages();
      }
    }

    final String snapshotType = type;
    final Integer snapshotTtl = ttlDays;
    final Integer snapshotMax = maxMessages;
    final Instant policyFrom = parseOccurredAt(occurredAt);
    jdbc.update(
        connection -> {
          java.sql.PreparedStatement statement =
              connection.prepareStatement(
                  "INSERT INTO conversation_retention_policy (conversation_id, retention_type,"
                      + " retention_ttl_days, retention_max_messages, policy_from, updated_at)"
                      + " VALUES (?, ?, ?, ?, ?, now())"
                      + " ON CONFLICT (conversation_id) DO UPDATE SET"
                      + " retention_type = EXCLUDED.retention_type,"
                      + " retention_ttl_days = EXCLUDED.retention_ttl_days,"
                      + " retention_max_messages = EXCLUDED.retention_max_messages,"
                      + " policy_from = EXCLUDED.policy_from,"
                      + " updated_at = now()"
                      + " WHERE conversation_retention_policy.policy_from IS NULL"
                      + " OR EXCLUDED.policy_from >= conversation_retention_policy.policy_from");
          statement.setObject(1, conversationId);
          statement.setString(2, snapshotType);
          setNullableInt(statement, 3, snapshotTtl);
          setNullableInt(statement, 4, snapshotMax);
          statement.setTimestamp(5, Timestamp.from(policyFrom));
          return statement;
        });
  }

  private static void setNullableInt(
      java.sql.PreparedStatement statement, int index, Integer value) throws java.sql.SQLException {
    if (value == null) {
      statement.setNull(index, Types.INTEGER);
    } else {
      statement.setInt(index, value);
    }
  }

  private static void acknowledge(Acknowledgment ack) {
    if (ack != null) {
      ack.acknowledge();
    }
  }
}
