package io.phoenixseal.message.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.phoenixseal.contracts.event.EventEnvelope;
import io.phoenixseal.message.domain.Outbox;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Outbox relay that polls unpublished outbox rows, publishes them to Redpanda, and marks them as
 * published. Runs every 500 ms, selects rows with {@code FOR UPDATE SKIP LOCKED} to avoid
 * collisions, stops the batch at the first publish failure, and retries with exponential backoff.
 */
@Component
public class OutboxRelay {

  private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
  private static final int BATCH_SIZE = 100;
  private static final int INITIAL_BACKOFF_SECONDS = 1;
  private static final int MAX_BACKOFF_SECONDS = 60;

  private final JdbcTemplate jdbc;
  private final KafkaTemplate<String, String> kafkaTemplate;
  private final ObjectMapper objectMapper;
  private final Timer publishLag;

  /**
   * Creates a new outbox relay.
   *
   * @param jdbc the JDBC template for database access
   * @param kafkaTemplate the Kafka template for publishing events
   * @param objectMapper the JSON object mapper
   * @param meterRegistry the meter registry for publish-lag metrics
   */
  public OutboxRelay(
      JdbcTemplate jdbc,
      KafkaTemplate<String, String> kafkaTemplate,
      ObjectMapper objectMapper,
      MeterRegistry meterRegistry) {
    this.jdbc = jdbc;
    this.kafkaTemplate = kafkaTemplate;
    this.objectMapper = objectMapper;
    this.publishLag =
        Timer.builder("message.outbox.publish.lag")
            .description("Time from outbox row creation to broker acknowledgement")
            .register(meterRegistry);
  }

  /**
   * Inserts a message.status.v1 event into the outbox.
   */
  public void insert(EventEnvelope<?> envelope, String headersJson) {
    try {
      String payload = objectMapper.writeValueAsString(envelope);
      jdbc.update(
          "INSERT INTO outbox (event_id, event_type, version, aggregate_id, "
              + "partition_key, payload, headers, created_at, next_attempt_at) "
              + "VALUES (?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, now(), now())",
          UUID.fromString(envelope.getEventId()),
          envelope.getType(),
          envelope.getVersion(),
          UUID.fromString(envelope.getConversationId()),
          envelope.getConversationId(),
          payload,
          headersJson);
    } catch (Exception e) {
      throw new RuntimeException("Failed to insert outbox event", e);
    }
  }

  /**
   * Polls for unpublished outbox rows and publishes them to Redpanda.
   *
   * <p>Selects up to 100 rows with {@code FOR UPDATE SKIP LOCKED}, publishes each in order, and
   * stops the batch at the first failure. On broker acknowledgement, marks {@code published_at} in
   * the same transaction. On failure, updates {@code attempts}, {@code next_attempt_at}, and
   * {@code last_error} in a separate transaction and does not process later rows in this batch.
   */
  @Scheduled(fixedDelay = 500)
  @Transactional
  public void publishUnpublished() {
    List<Outbox> rows =
        jdbc.query(
            "SELECT id, event_id, event_type, version, aggregate_id, partition_key, payload, "
                + "headers, created_at, published_at, attempts, next_attempt_at, last_error "
                + "FROM outbox "
                + "WHERE published_at IS NULL "
                + "AND (next_attempt_at IS NULL OR next_attempt_at <= now()) "
                + "ORDER BY id "
                + "LIMIT ? FOR UPDATE SKIP LOCKED",
            (rs, rowNum) -> mapRow(rs),
            BATCH_SIZE);

    if (rows.isEmpty()) {
      return;
    }

    for (Outbox row : rows) {
      try {
        publishRow(row);
        markPublished(row.getId());
      } catch (Exception e) {
        handlePublishFailure(row, e);
        // Stop the batch at the first failure; do not skip ahead
        break;
      }
    }
  }

  private void publishRow(Outbox row) {
    final String key = row.getPartitionKey();
    final String value = row.getPayload();

    // Build headers: eventId, type, version, correlationId
    List<Header> headers = new java.util.ArrayList<>();
    headers.add(new RecordHeader("eventId", row.getEventId().toString().getBytes()));
    headers.add(new RecordHeader("type", row.getEventType().getBytes()));
    headers.add(new RecordHeader("version", String.valueOf(row.getVersion()).getBytes()));

    // Extract correlationId from headers JSON
    String correlationId = extractCorrelationId(row.getHeaders());
    if (correlationId != null && !correlationId.isEmpty()) {
      headers.add(new RecordHeader("correlationId", correlationId.getBytes()));
    }

    ProducerRecord<String, String> record =
        new ProducerRecord<>(
            row.getEventType() + ".v" + row.getVersion(), null, key, value, headers);

    SendResult<String, String> result = kafkaTemplate.send(record).join();

    if (row.getCreatedAt() != null) {
      long lagNanos = Duration.between(row.getCreatedAt(), Instant.now()).toNanos();
      publishLag.record(Math.max(0L, lagNanos), TimeUnit.NANOSECONDS);
    }

    log.debug(
        "Published outbox row id={} eventId={} to partition={} offset={}",
        row.getId(),
        row.getEventId(),
        result.getRecordMetadata().partition(),
        result.getRecordMetadata().offset());
  }

  private String extractCorrelationId(String headersJson) {
    if (headersJson == null || headersJson.isEmpty() || headersJson.equals("{}")) {
      return null;
    }
    try {
      @SuppressWarnings("unchecked")
      java.util.Map<String, Object> map = objectMapper.readValue(headersJson, java.util.Map.class);
      Object cid = map.get("correlationId");
      return cid != null ? cid.toString() : null;
    } catch (Exception e) {
      log.warn("Failed to parse outbox headers JSON: {}", headersJson, e);
      return null;
    }
  }

  private void markPublished(Long outboxId) {
    jdbc.update("UPDATE outbox SET published_at = now() WHERE id = ?", outboxId);
  }

  private void handlePublishFailure(Outbox row, Exception e) {
    int nextAttempt = row.getAttempts() + 1;
    int backoffSeconds =
        Math.min(INITIAL_BACKOFF_SECONDS * (1 << (nextAttempt - 1)), MAX_BACKOFF_SECONDS);
    Instant nextAttemptAt = Instant.now().plusSeconds(backoffSeconds);
    String errorMessage = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();

    jdbc.update(
        "UPDATE outbox SET attempts = ?, next_attempt_at = ?, last_error = ? WHERE id = ?",
        nextAttempt,
        nextAttemptAt,
        errorMessage,
        row.getId());

    log.warn(
        "Failed to publish outbox row id={} eventId={}, attempt={}, nextAttemptAt={}, error={}",
        row.getId(),
        row.getEventId(),
        nextAttempt,
        nextAttemptAt,
        errorMessage,
        e);
  }

  private Outbox mapRow(java.sql.ResultSet rs) throws java.sql.SQLException {
    Outbox outbox = new Outbox();
    outbox.setId(rs.getLong("id"));
    outbox.setEventId((UUID) rs.getObject("event_id"));
    outbox.setEventType(rs.getString("event_type"));
    outbox.setVersion(rs.getInt("version"));
    outbox.setAggregateId((UUID) rs.getObject("aggregate_id"));
    outbox.setPartitionKey(rs.getString("partition_key"));
    outbox.setPayload(rs.getString("payload"));
    outbox.setHeaders(rs.getString("headers"));
    outbox.setCreatedAt(rs.getTimestamp("created_at").toInstant());
    java.sql.Timestamp pubAt = rs.getTimestamp("published_at");
    outbox.setPublishedAt(pubAt != null ? pubAt.toInstant() : null);
    outbox.setAttempts(rs.getInt("attempts"));
    java.sql.Timestamp nextAt = rs.getTimestamp("next_attempt_at");
    outbox.setNextAttemptAt(nextAt != null ? nextAt.toInstant() : null);
    outbox.setLastError(rs.getString("last_error"));
    return outbox;
  }
}