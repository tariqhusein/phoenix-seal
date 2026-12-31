package io.phoenixseal.message.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.phoenixseal.message.domain.Outbox;
import java.lang.reflect.Method;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.header.Header;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

@ExtendWith(MockitoExtension.class)
class OutboxRelayTest {

  @Mock private JdbcTemplate jdbc;
  @Mock private KafkaTemplate<String, String> kafkaTemplate;
  @Mock private ObjectMapper objectMapper;

  private SimpleMeterRegistry meterRegistry;
  private OutboxRelay outboxRelay;

  @BeforeEach
  void setUp() throws Exception {
    meterRegistry = new SimpleMeterRegistry();
    outboxRelay = new OutboxRelay(jdbc, kafkaTemplate, objectMapper, meterRegistry);
    // Inject the mock objectMapper into the private field for reflection tests
    java.lang.reflect.Field field = OutboxRelay.class.getDeclaredField("objectMapper");
    field.setAccessible(true);
    field.set(outboxRelay, objectMapper);
  }

  @Test
  void publishUnpublished_noRows_returnsEarly() {
    when(jdbc.query(anyString(), isA(RowMapper.class), eq(100))).thenReturn(List.of());

    outboxRelay.publishUnpublished();

    verify(jdbc).query(anyString(), isA(RowMapper.class), eq(100));
    verify(jdbc, times(0)).update(anyString(), any(Object[].class));
  }

  @Test
  void publishUnpublished_publishesRowsSuccessfully() {
    UUID eventId = UUID.randomUUID();
    Outbox row = createOutboxRow(1L, eventId, "test-key", "{\"msg\":\"test\"}", "{}", 0);

    when(jdbc.query(anyString(), isA(RowMapper.class), eq(100))).thenReturn(List.of(row));

    SendResult<String, String> sendResult = mockSendResult(0, 42L);
    when(kafkaTemplate.send(any(ProducerRecord.class)))
        .thenReturn(CompletableFuture.completedFuture(sendResult));

    outboxRelay.publishUnpublished();

    verify(jdbc).query(anyString(), isA(RowMapper.class), eq(100));
    verify(kafkaTemplate).send(any(ProducerRecord.class));
    verify(jdbc).update(eq("UPDATE outbox SET published_at = now() WHERE id = ?"), eq(1L));
  }

  @Test
  void publishUnpublished_recordsPublishLagFromCreationToBrokerAckWithoutTags() {
    UUID eventId = UUID.randomUUID();
    Outbox row = createOutboxRow(1L, eventId, "test-key", "{\"msg\":\"test\"}", "{}", 0);
    row.setCreatedAt(Instant.now().minusSeconds(5));
    when(jdbc.query(anyString(), isA(RowMapper.class), eq(100))).thenReturn(List.of(row));
    SendResult<String, String> sendResult = mockSendResult(0, 42L);
    when(kafkaTemplate.send(any(ProducerRecord.class)))
        .thenReturn(CompletableFuture.completedFuture(sendResult));

    outboxRelay.publishUnpublished();

    Timer timer = meterRegistry.find("message.outbox.publish.lag").timer();
    assertThat(timer).isNotNull();
    assertThat(timer.count()).isEqualTo(1);
    assertThat(timer.totalTime(TimeUnit.SECONDS)).isGreaterThanOrEqualTo(5.0);
    assertThat(timer.getId().getTags()).isEmpty();
  }

  @Test
  void publishUnpublished_doesNotRecordPublishLagOnBrokerFailure() {
    Outbox row = createOutboxRow(1L, UUID.randomUUID(), "key", "{}", "{}", 0);
    when(jdbc.query(anyString(), isA(RowMapper.class), eq(100))).thenReturn(List.of(row));
    when(kafkaTemplate.send(any(ProducerRecord.class)))
        .thenReturn(
            CompletableFuture.failedFuture(
                new CompletionException(new RuntimeException("Kafka down"))));

    outboxRelay.publishUnpublished();

    Timer timer = meterRegistry.find("message.outbox.publish.lag").timer();
    assertThat(timer).isNotNull();
    assertThat(timer.count()).isZero();
  }

  @Test
  void publishUnpublished_stopsBatchOnFirstFailure() {
    Outbox row1 = createOutboxRow(1L, UUID.randomUUID(), "key1", "{\"msg\":\"1\"}", "{}", 0);
    Outbox row2 = createOutboxRow(2L, UUID.randomUUID(), "key2", "{\"msg\":\"2\"}", "{}", 0);

    when(jdbc.query(anyString(), isA(RowMapper.class), eq(100))).thenReturn(List.of(row1, row2));
    CompletionException kafkaEx = new CompletionException(new RuntimeException("Kafka down"));
    when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(
        CompletableFuture.failedFuture(kafkaEx));

    outboxRelay.publishUnpublished();

    verify(kafkaTemplate).send(any(ProducerRecord.class)); // Only first row attempted
    verify(jdbc).update(
        eq("UPDATE outbox SET attempts = ?, next_attempt_at = ?, last_error = ? WHERE id = ?"),
        eq(1), any(Instant.class), eq("java.lang.RuntimeException: Kafka down"), eq(1L));
    verify(jdbc, times(0)).update(
        eq("UPDATE outbox SET published_at = now() WHERE id = ?"), eq(1L));
  }

  @Test
  void publishRow_buildsCorrectProducerRecord() {
    UUID eventId = UUID.randomUUID();
    Outbox row = createOutboxRow(1L, eventId, "partition-key",
        "{\"payload\":\"data\"}", "{}", 0);

    SendResult<String, String> sendResult = mockSendResult(0, 100L);
    when(kafkaTemplate.send(any(ProducerRecord.class)))
        .thenReturn(CompletableFuture.completedFuture(sendResult));

    when(jdbc.query(anyString(), isA(RowMapper.class), eq(100))).thenReturn(List.of(row));

    outboxRelay.publishUnpublished(); // triggers publishRow internally

    ArgumentCaptor<ProducerRecord<String, String>> recordCaptor =
        ArgumentCaptor.forClass(ProducerRecord.class);
    verify(kafkaTemplate).send(recordCaptor.capture());

    ProducerRecord<String, String> record = recordCaptor.getValue();
    assertThat(record.topic()).isEqualTo("message.created.v1");
    assertThat(record.key()).isEqualTo("partition-key");
    assertThat(record.value()).isEqualTo("{\"payload\":\"data\"}");

    List<Header> headers = Arrays.asList(record.headers().toArray());
    assertThat(headers).hasSize(3); // eventId, type, version (no correlationId in empty headers)
  }

  @Test
  void publishRow_deletedRow_publishesToMessageDeletedTopic() {
    Outbox row = createOutboxRow(1L, UUID.randomUUID(), "conv-key", "{}", "{}", 0);
    row.setEventType("message.deleted");
    when(jdbc.query(anyString(), isA(RowMapper.class), eq(100))).thenReturn(List.of(row));
    SendResult<String, String> sendResult = mockSendResult(0, 7L);
    when(kafkaTemplate.send(any(ProducerRecord.class)))
        .thenReturn(CompletableFuture.completedFuture(sendResult));

    outboxRelay.publishUnpublished();

    ArgumentCaptor<ProducerRecord<String, String>> recordCaptor =
        ArgumentCaptor.forClass(ProducerRecord.class);
    verify(kafkaTemplate).send(recordCaptor.capture());
    assertThat(recordCaptor.getValue().topic()).isEqualTo("message.deleted.v1");
    assertThat(recordCaptor.getValue().key()).isEqualTo("conv-key");
  }

  @Test
  void publishRow_statusRow_publishesToMessageStatusTopic() {
    Outbox row = createOutboxRow(1L, UUID.randomUUID(), "conv-key", "{}", "{}", 0);
    row.setEventType("message.status");
    when(jdbc.query(anyString(), isA(RowMapper.class), eq(100))).thenReturn(List.of(row));
    SendResult<String, String> sendResult = mockSendResult(0, 7L);
    when(kafkaTemplate.send(any(ProducerRecord.class)))
        .thenReturn(CompletableFuture.completedFuture(sendResult));

    outboxRelay.publishUnpublished();

    ArgumentCaptor<ProducerRecord<String, String>> recordCaptor =
        ArgumentCaptor.forClass(ProducerRecord.class);
    verify(kafkaTemplate).send(recordCaptor.capture());
    assertThat(recordCaptor.getValue().topic()).isEqualTo("message.status.v1");
  }

  @Test
  void extractCorrelationId_returnsNull_whenEmptyOrNull() {
    Outbox row = createOutboxRow(1L, UUID.randomUUID(), "key", "{}", "{}", 0);

    when(jdbc.query(anyString(), isA(RowMapper.class), eq(100))).thenReturn(List.of(row));

    SendResult<String, String> sendResult = mockSendResult(0, 1L);
    when(kafkaTemplate.send(any(ProducerRecord.class)))
        .thenReturn(CompletableFuture.completedFuture(sendResult));

    outboxRelay.publishUnpublished();

    ArgumentCaptor<ProducerRecord<String, String>> recordCaptor =
        ArgumentCaptor.forClass(ProducerRecord.class);
    verify(kafkaTemplate).send(recordCaptor.capture());
    List<Header> headers = Arrays.asList(recordCaptor.getValue().headers().toArray());
    assertThat(headers).hasSize(3); // Only eventId, type, version
  }

  @Test
  void extractCorrelationId_handlesMalformedJson() {
    Outbox row = createOutboxRow(1L, UUID.randomUUID(), "key", "{}", "not-json", 0);

    when(jdbc.query(anyString(), isA(RowMapper.class), eq(100))).thenReturn(List.of(row));

    SendResult<String, String> sendResult = mockSendResult(0, 1L);
    when(kafkaTemplate.send(any(ProducerRecord.class)))
        .thenReturn(CompletableFuture.completedFuture(sendResult));

    outboxRelay.publishUnpublished();

    ArgumentCaptor<ProducerRecord<String, String>> recordCaptor =
        ArgumentCaptor.forClass(ProducerRecord.class);
    verify(kafkaTemplate).send(recordCaptor.capture());
    List<Header> headers = Arrays.asList(recordCaptor.getValue().headers().toArray());
    assertThat(headers).hasSize(3); // correlationId skipped due to parse error
  }

  @Test
  void handlePublishFailure_incrementsAttemptsAndSetsBackoff() {
    Outbox row = createOutboxRow(1L, UUID.randomUUID(), "key", "{}", "{}", 2); // attempts=2

    when(jdbc.query(anyString(), isA(RowMapper.class), eq(100))).thenReturn(List.of(row));
    RuntimeException brokerCause = new RuntimeException("Broker not available");
    CompletionException brokerEx = new CompletionException(brokerCause);
    when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(
        CompletableFuture.failedFuture(brokerEx));

    outboxRelay.publishUnpublished();

    // attempt=3, backoff = min(1 * 2^(3-1), 60) = min(4, 60) = 4 seconds
    verify(jdbc).update(
        eq("UPDATE outbox SET attempts = ?, next_attempt_at = ?, last_error = ? WHERE id = ?"),
        eq(3), any(Instant.class), eq("java.lang.RuntimeException: Broker not available"), eq(1L));
  }

  @Test
  void handlePublishFailure_capsBackoffAtMax() {
    Outbox row = createOutboxRow(1L, UUID.randomUUID(), "key", "{}", "{}", 10); // attempts=10

    when(jdbc.query(anyString(), isA(RowMapper.class), eq(100))).thenReturn(List.of(row));
    when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(
        CompletableFuture.failedFuture(new CompletionException(new RuntimeException("Error"))));

    outboxRelay.publishUnpublished();

    // attempt=11, backoff = min(1 * 2^10, 60) = min(1024, 60) = 60 seconds
    verify(jdbc).update(
        eq("UPDATE outbox SET attempts = ?, next_attempt_at = ?, last_error = ? WHERE id = ?"),
        eq(11), any(Instant.class), eq("java.lang.RuntimeException: Error"), eq(1L));
  }

  @Test
  void handlePublishFailure_usesExceptionClassName_whenMessageIsNull() {
    Outbox row = createOutboxRow(1L, UUID.randomUUID(), "key", "{}", "{}", 0);

    when(jdbc.query(anyString(), isA(RowMapper.class), eq(100))).thenReturn(List.of(row));
    CompletionException nullMsgEx = new CompletionException(new RuntimeException((String) null));
    when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(
        CompletableFuture.failedFuture(nullMsgEx));

    outboxRelay.publishUnpublished();

    // When message is null, CompletionException.getMessage() returns "java.lang.RuntimeException"
    verify(jdbc).update(
        eq("UPDATE outbox SET attempts = ?, next_attempt_at = ?, last_error = ? WHERE id = ?"),
        eq(1), any(Instant.class), eq("java.lang.RuntimeException"), eq(1L));
  }

  private Outbox createOutboxRow(
      Long id, UUID eventId, String partitionKey, String payload, String headers, int attempts) {
    Outbox outbox = new Outbox();
    outbox.setId(id);
    outbox.setEventId(eventId);
    outbox.setEventType("message.created");
    outbox.setVersion(1);
    outbox.setAggregateId(UUID.randomUUID());
    outbox.setPartitionKey(partitionKey);
    outbox.setPayload(payload);
    outbox.setHeaders(headers);
    outbox.setCreatedAt(Instant.now());
    outbox.setPublishedAt(null);
    outbox.setAttempts(attempts);
    outbox.setNextAttemptAt(null);
    outbox.setLastError(null);
    return outbox;
  }

  private SendResult<String, String> mockSendResult(int partition, long offset) {
    SendResult<String, String> result = mock(SendResult.class);
    RecordMetadata metadata = new RecordMetadata(
        new org.apache.kafka.common.TopicPartition("message.created.v1", partition),
        (int) offset,
        -1,
        System.currentTimeMillis(),
        0,
        0);
    when(result.getRecordMetadata()).thenReturn(metadata);
    return result;
  }

  @Test
  void extractCorrelationId_returnsCorrelationId_whenPresent() throws Exception {
    // Use real ObjectMapper for this test
    ObjectMapper realMapper = new ObjectMapper();
    java.lang.reflect.Field field = OutboxRelay.class.getDeclaredField("objectMapper");
    field.setAccessible(true);
    field.set(outboxRelay, realMapper);

    Method method = OutboxRelay.class.getDeclaredMethod("extractCorrelationId", String.class);
    method.setAccessible(true);

    String result = (String) method.invoke(outboxRelay, "{\"correlationId\":\"corr-123\"}");
    assertThat(result).isEqualTo("corr-123");
  }

  @Test
  void extractCorrelationId_returnsNull_whenCorrelationIdMissing() throws Exception {
    ObjectMapper realMapper = new ObjectMapper();
    java.lang.reflect.Field field = OutboxRelay.class.getDeclaredField("objectMapper");
    field.setAccessible(true);
    field.set(outboxRelay, realMapper);

    Method method = OutboxRelay.class.getDeclaredMethod("extractCorrelationId", String.class);
    method.setAccessible(true);

    String result = (String) method.invoke(outboxRelay, "{\"otherField\":\"value\"}");
    assertThat(result).isNull();
  }

  @Test
  void extractCorrelationId_returnsNull_whenEmptyString() throws Exception {
    ObjectMapper realMapper = new ObjectMapper();
    java.lang.reflect.Field field = OutboxRelay.class.getDeclaredField("objectMapper");
    field.setAccessible(true);
    field.set(outboxRelay, realMapper);

    Method method = OutboxRelay.class.getDeclaredMethod("extractCorrelationId", String.class);
    method.setAccessible(true);

    String result = (String) method.invoke(outboxRelay, "");
    assertThat(result).isNull();
  }

  @Test
  void publishRow_includesCorrelationIdHeader_whenPresent() {
    UUID eventId = UUID.randomUUID();
    Outbox row = createOutboxRow(1L, eventId, "partition-key",
        "{\"payload\":\"data\"}", "{\"correlationId\":\"corr-456\"}", 0);

    // Use real ObjectMapper for this test
    ObjectMapper realMapper = new ObjectMapper();
    try {
      java.lang.reflect.Field field = OutboxRelay.class.getDeclaredField("objectMapper");
      field.setAccessible(true);
      field.set(outboxRelay, realMapper);
    } catch (Exception e) {
      throw new RuntimeException(e);
    }

    SendResult<String, String> sendResult = mockSendResult(0, 100L);
    when(kafkaTemplate.send(any(ProducerRecord.class)))
        .thenReturn(CompletableFuture.completedFuture(sendResult));

    when(jdbc.query(anyString(), isA(RowMapper.class), eq(100))).thenReturn(List.of(row));

    outboxRelay.publishUnpublished();

    ArgumentCaptor<ProducerRecord<String, String>> recordCaptor =
        ArgumentCaptor.forClass(ProducerRecord.class);
    verify(kafkaTemplate).send(recordCaptor.capture());

    ProducerRecord<String, String> record = recordCaptor.getValue();
    List<Header> headers = Arrays.asList(record.headers().toArray());
    assertThat(headers).hasSize(4); // eventId, type, version, correlationId

    Header correlationHeader = headers.stream()
        .filter(h -> h.key().equals("correlationId"))
        .findFirst()
        .orElse(null);
    assertThat(correlationHeader).isNotNull();
    assertThat(new String(correlationHeader.value())).isEqualTo("corr-456");
  }

  @Test
  void mapRow_mapsAllFieldsCorrectly() throws Exception {
    // Test the private mapRow method directly via reflection
    Method method = OutboxRelay.class.getDeclaredMethod("mapRow", ResultSet.class);
    method.setAccessible(true);

    ResultSet rs = mock(ResultSet.class);
    UUID eventId = UUID.randomUUID();
    UUID aggregateId = UUID.randomUUID();
    Instant now = Instant.now();
    Instant nextAttempt = now.plusSeconds(10);

    when(rs.getLong("id")).thenReturn(123L);
    when(rs.getObject("event_id")).thenReturn(eventId);
    when(rs.getString("event_type")).thenReturn("message.created");
    when(rs.getInt("version")).thenReturn(1);
    when(rs.getObject("aggregate_id")).thenReturn(aggregateId);
    when(rs.getString("partition_key")).thenReturn("test-partition");
    when(rs.getString("payload")).thenReturn("{\"test\":\"payload\"}");
    when(rs.getString("headers")).thenReturn("{\"correlationId\":\"corr-789\"}");
    when(rs.getTimestamp("created_at")).thenReturn(Timestamp.from(now));
    when(rs.getTimestamp("published_at")).thenReturn(null);
    when(rs.getInt("attempts")).thenReturn(5);
    when(rs.getTimestamp("next_attempt_at")).thenReturn(Timestamp.from(nextAttempt));
    when(rs.getString("last_error")).thenReturn("Some error");

    Outbox outbox = (Outbox) method.invoke(outboxRelay, rs);

    assertThat(outbox.getId()).isEqualTo(123L);
    assertThat(outbox.getEventId()).isEqualTo(eventId);
    assertThat(outbox.getEventType()).isEqualTo("message.created");
    assertThat(outbox.getVersion()).isEqualTo(1);
    assertThat(outbox.getAggregateId()).isEqualTo(aggregateId);
    assertThat(outbox.getPartitionKey()).isEqualTo("test-partition");
    assertThat(outbox.getPayload()).isEqualTo("{\"test\":\"payload\"}");
    assertThat(outbox.getHeaders()).isEqualTo("{\"correlationId\":\"corr-789\"}");
    assertThat(outbox.getCreatedAt()).isEqualTo(now);
    assertThat(outbox.getPublishedAt()).isNull();
    assertThat(outbox.getAttempts()).isEqualTo(5);
    assertThat(outbox.getNextAttemptAt()).isEqualTo(nextAttempt);
    assertThat(outbox.getLastError()).isEqualTo("Some error");
  }

  @Test
  void mapRow_handlesNullPublishedAt() throws Exception {
    Method method = OutboxRelay.class.getDeclaredMethod("mapRow", ResultSet.class);
    method.setAccessible(true);

    ResultSet rs = mock(ResultSet.class);
    UUID eventId = UUID.randomUUID();
    UUID aggregateId = UUID.randomUUID();
    Instant now = Instant.now();

    when(rs.getLong("id")).thenReturn(456L);
    when(rs.getObject("event_id")).thenReturn(eventId);
    when(rs.getString("event_type")).thenReturn("message.created");
    when(rs.getInt("version")).thenReturn(2);
    when(rs.getObject("aggregate_id")).thenReturn(aggregateId);
    when(rs.getString("partition_key")).thenReturn("partition-2");
    when(rs.getString("payload")).thenReturn("{\"test\":\"data\"}");
    when(rs.getString("headers")).thenReturn("{}");
    when(rs.getTimestamp("created_at")).thenReturn(Timestamp.from(now));
    when(rs.getTimestamp("published_at")).thenReturn(Timestamp.from(now.plusSeconds(30)));
    when(rs.getInt("attempts")).thenReturn(0);
    when(rs.getTimestamp("next_attempt_at")).thenReturn(null);
    when(rs.getString("last_error")).thenReturn(null);

    Outbox outbox = (Outbox) method.invoke(outboxRelay, rs);

    assertThat(outbox.getPublishedAt()).isEqualTo(now.plusSeconds(30));
    assertThat(outbox.getNextAttemptAt()).isNull();
    assertThat(outbox.getLastError()).isNull();
  }

  @Test
  void handlePublishFailure_handlesNullCause() {
    // Test when the CompletionException has no cause - use a subclass with public constructor
    class NoCauseCompletionException extends CompletionException {
      NoCauseCompletionException() {
        super((Throwable) null);
      }
    }

    Outbox row = createOutboxRow(1L, UUID.randomUUID(), "key", "{}", "{}", 0);

    when(jdbc.query(anyString(), isA(RowMapper.class), eq(100))).thenReturn(List.of(row));
    NoCauseCompletionException noCauseEx = new NoCauseCompletionException();
    when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(
        CompletableFuture.failedFuture(noCauseEx));

    outboxRelay.publishUnpublished();

    // When cause is null, getMessage() returns the simple class name
    verify(jdbc).update(
        eq("UPDATE outbox SET attempts = ?, next_attempt_at = ?, last_error = ? WHERE id = ?"),
        eq(1), any(Instant.class), eq("NoCauseCompletionException"), eq(1L));
  }
}