package io.phoenixseal.message.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.contracts.event.EventEnvelope;
import io.phoenixseal.contracts.event.FanoutResumedV1;
import io.phoenixseal.contracts.event.MessageCreatedV1;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Integration test for fanout restart recovery.
 *
 * <p>Verifies that when a fanout is interrupted (worker stop / app restart) and restarted,
 * every participant has exactly one pending receipt and no duplicate derived status events.
 * A {@code fanout.resumed.v1} event is emitted on resume from checkpoint.
 *
 * <p>PostgreSQL and Redpanda are started directly via the Podman CLI rather than Testcontainers'
 * {@code @Container} support. Uses real Postgres and Redpanda.
 */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {
        "phoenixseal.dev.jwt.secret=test-secret",
        "phoenixseal.dev.seed=false",
        "spring.flyway.enabled=true"
    })
class FanoutRestartRecoveryTest {

  // ─── Container setup (mirrors MessageServiceIntegrationTest with distinct names/ports) ───

  private static final String POSTGRES_IMAGE = "postgres:16-alpine";
  private static final String POSTGRES_DB = "message_db";
  private static final String POSTGRES_USER = "phoenixseal";
  private static final String POSTGRES_PASSWORD = "phoenixseal";
  private static final String POSTGRES_CONTAINER = "fanout-recovery-postgres";

  private static final String REDPANDA_IMAGE = "docker.io/redpandadata/redpanda:v24.3.7";
  private static final String REDPANDA_CONTAINER = "fanout-recovery-redpanda";

  private static String jdbcUrl;
  private static String kafkaBootstrapServers;

  static {
    try {
      // Remove any leftover containers from a previous run
      runPodman("rm", "-f", POSTGRES_CONTAINER);
      runPodman("rm", "-f", REDPANDA_CONTAINER);

      // Start PostgreSQL with a random host port mapped to 5432 inside the container
      runPodman(
          "run",
          "-d",
          "--name",
          POSTGRES_CONTAINER,
          "-e",
          "POSTGRES_DB=" + POSTGRES_DB,
          "-e",
          "POSTGRES_USER=" + POSTGRES_USER,
          "-e",
          "POSTGRES_PASSWORD=" + POSTGRES_PASSWORD,
          "-P",
          POSTGRES_IMAGE);

      // Discover the host port mapped to container port 5432
      String portOutput = runPodman("port", POSTGRES_CONTAINER, "5432/tcp");
      String hostPort = portOutput.trim().split(":")[1];
      jdbcUrl = "jdbc:postgresql://localhost:" + hostPort + "/" + POSTGRES_DB;

      // Wait for PostgreSQL to accept connections
      waitForPostgres(hostPort);

      // Start Redpanda on fixed host port 19092 (distinct from MessageServiceIntegrationTest)
      runPodman(
          "run",
          "-d",
          "--name",
          REDPANDA_CONTAINER,
          "-p",
          "19092:19092",
          "-p",
          "19644:9644",
          REDPANDA_IMAGE,
          "redpanda",
          "start",
          "--overprovisioned",
          "--smp=1",
          "--memory=1G",
          "--reserve-memory=0M",
          "--node-id=0",
          "--check=false",
          "--kafka-addr=PLAINTEXT://0.0.0.0:29092,OUTSIDE://0.0.0.0:19092",
          "--advertise-kafka-addr=PLAINTEXT://redpanda:29092,OUTSIDE://localhost:19092");

      // Wait for Redpanda to accept connections
      waitForRedpanda();
      kafkaBootstrapServers = "localhost:19092";
    } catch (Exception e) {
      throw new IllegalStateException("Failed to start containers", e);
    }
  }

  private static void waitForPostgres(String hostPort) throws Exception {
    for (int i = 0; i < 60; i++) {
      try (java.net.Socket socket = new java.net.Socket()) {
        socket.connect(
            new java.net.InetSocketAddress("localhost", Integer.parseInt(hostPort)), 1000);
        return;
      } catch (IOException ignored) {
        // PostgreSQL not yet accepting connections; retry below
      }
      Thread.sleep(500);
    }
    throw new IllegalStateException("PostgreSQL did not become ready in time");
  }

  private static void waitForRedpanda() throws Exception {
    for (int i = 0; i < 60; i++) {
      try (java.net.Socket socket = new java.net.Socket()) {
        socket.connect(new java.net.InetSocketAddress("localhost", 19092), 1000);
        return;
      } catch (IOException ignored) {
        // Redpanda not yet accepting connections; retry below
      }
      Thread.sleep(500);
    }
    throw new IllegalStateException("Redpanda did not become ready in time");
  }

  private static String runPodman(String... args) throws Exception {
    java.util.List<String> cmd = new ArrayList<>();
    cmd.add("podman");
    cmd.addAll(java.util.Arrays.asList(args));
    ProcessBuilder pb = new ProcessBuilder(cmd);
    pb.redirectErrorStream(true);
    Process process = pb.start();
    String output = readFully(process.getInputStream());
    int exitCode = process.waitFor();
    if (exitCode != 0) {
      throw new IOException(
          "podman " + String.join(" ", args) + " failed (exit " + exitCode + "): " + output);
    }
    return output;
  }

  private static String readFully(java.io.InputStream in) throws IOException {
    StringBuilder sb = new StringBuilder();
    try (BufferedReader reader =
            new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
      String line;
      while ((line = reader.readLine()) != null) {
        sb.append(line).append('\n');
      }
    }
    return sb.toString();
  }

  @AfterAll
  static void cleanup() {
    try {
      runPodman("stop", POSTGRES_CONTAINER);
    } catch (Exception ignored) {
      // Best-effort stop; container may already be gone
    }
    try {
      runPodman("rm", POSTGRES_CONTAINER);
    } catch (Exception ignored) {
      // Best-effort remove; container may already be gone
    }
    try {
      runPodman("stop", REDPANDA_CONTAINER);
    } catch (Exception ignored) {
      // Best-effort stop; container may already be gone
    }
    try {
      runPodman("rm", REDPANDA_CONTAINER);
    } catch (Exception ignored) {
      // Best-effort remove; container may already be gone
    }
  }

  // ─── Spring context configuration ───

  @DynamicPropertySource
  static void datasourceProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", () -> jdbcUrl);
    registry.add("spring.datasource.username", () -> POSTGRES_USER);
    registry.add("spring.datasource.password", () -> POSTGRES_PASSWORD);
    registry.add("spring.kafka.bootstrap-servers", () -> kafkaBootstrapServers);
  }

  @TestConfiguration
  static class TestConfig {

    @Bean
    ObjectMapper objectMapper() {
      return new ObjectMapper();
    }

    @Bean
    ProducerFactory<String, String> producerFactory() {
      Map<String, Object> props = new HashMap<>();
      props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafkaBootstrapServers);
      props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
      props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
      props.put(ProducerConfig.ACKS_CONFIG, "all");
      props.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
      return new DefaultKafkaProducerFactory<>(props);
    }

    @Bean
    KafkaTemplate<String, String> kafkaTemplate(ProducerFactory<String, String> producerFactory) {
      return new KafkaTemplate<>(producerFactory);
    }
  }

  // ─── Test dependencies ───

  @Autowired private FanoutService fanoutService;
  @Autowired private JdbcTemplate jdbc;
  private final ObjectMapper mapper = new ObjectMapper();

  // ─── Test constants ───

  private static final UUID CONVERSATION_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000001");
  private static final UUID SENDER_USER_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000022");
  private static final UUID RECIPIENT_DEVICE_1 =
      UUID.fromString("00000000-0000-4000-8000-000000000111");
  private static final UUID RECIPIENT_DEVICE_2 =
      UUID.fromString("00000000-0000-4000-8000-000000000112");
  private static final UUID RECIPIENT_DEVICE_3 =
      UUID.fromString("00000000-0000-4000-8000-000000000113");

  // ─── Test lifecycle ───

  @BeforeEach
  void resetTables() {
    jdbc.execute("DELETE FROM outbox");
    jdbc.execute("DELETE FROM receipts");
    jdbc.execute("DELETE FROM fanout_checkpoints");
    jdbc.update("DELETE FROM conversation_member_ref WHERE conversation_id = ?", CONVERSATION_ID);
    jdbc.update("DELETE FROM conversation_ref WHERE conversation_id = ?", CONVERSATION_ID);
  }

  // ─── Helpers ───

  private void ensureConversationAndMembers() {
    jdbc.update(
        "INSERT INTO conversation_ref (conversation_id, created_at) VALUES (?, now()) "
            + "ON CONFLICT (conversation_id) DO NOTHING",
        CONVERSATION_ID);
    jdbc.update(
        "INSERT INTO conversation_member_ref (conversation_id, user_id) VALUES (?, ?), (?, ?) "
            + "ON CONFLICT (conversation_id, user_id) DO NOTHING",
        CONVERSATION_ID,
        SENDER_USER_ID,
        CONVERSATION_ID,
        UUID.randomUUID());
  }

  private void seedCheckpoint(
      UUID conversationId,
      Long messageSeq,
      UUID lastProcessedDeviceId,
      boolean completed) {
    jdbc.update(
        "INSERT INTO fanout_checkpoints (conversation_id, message_seq, "
            + "last_processed_device_id, completed, started_at) "
            + "VALUES (?, ?, ?, ?, now()) "
            + "ON CONFLICT (conversation_id, message_seq) DO NOTHING",
        conversationId,
        messageSeq,
        lastProcessedDeviceId,
        completed);
  }

  private EventEnvelope<MessageCreatedV1> createEventEnvelope(List<String> recipientDeviceIds) {
    EventEnvelope<MessageCreatedV1> envelope = new EventEnvelope<>();
    envelope.setEventId(UUID.randomUUID().toString());
    envelope.setType("message.created");
    envelope.setVersion(1);
    envelope.setOccurredAt(Instant.now().toString());
    envelope.setProducer("message-service");
    envelope.setCorrelationId("corr-123");
    envelope.setConversationId(CONVERSATION_ID.toString());

    MessageCreatedV1 payload = new MessageCreatedV1();
    payload.setMessageId(UUID.randomUUID().toString());
    payload.setSeq(1L);
    payload.setSenderUserId(SENDER_USER_ID.toString());
    payload.setSenderDeviceId(UUID.randomUUID().toString());
    payload.setClientMessageId("msg-1");
    payload.setContentType("CIPHERTEXT");
    payload.setCreatedAt(Instant.now().toString());
    payload.setRecipientDeviceIds(recipientDeviceIds);
    envelope.setPayload(payload);

    return envelope;
  }

  private long countOutboxEvents(String eventType) {
    Long count =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM outbox WHERE event_type = ?", Long.class, eventType);
    return count != null ? count : 0L;
  }

  private List<JsonNode> parseOutboxPayloads(String eventType) throws IOException {
    List<String> payloads =
        jdbc.queryForList(
            "SELECT payload::text FROM outbox WHERE event_type = ? ORDER BY id",
            String.class,
            eventType);
    return payloads.stream()
        .map(
            s -> {
              try {
                return mapper.readTree(s);
              } catch (IOException e) {
                throw new RuntimeException(e);
              }
            })
        .collect(Collectors.toList());
  }

  // ─── Test cases ───

  @Test
  void resumedFanoutCreatesExactlyOnePendingReceiptPerDevice() {
    // Given: conversation + members exist, and a checkpoint simulating mid-fanout crash
    ensureConversationAndMembers();
    seedCheckpoint(CONVERSATION_ID, 1L, RECIPIENT_DEVICE_1, false);

    // When: reprocessing the message.created event (simulates restart)
    EventEnvelope<MessageCreatedV1> envelope =
        createEventEnvelope(
            List.of(
                RECIPIENT_DEVICE_1.toString(),
                RECIPIENT_DEVICE_2.toString(),
                RECIPIENT_DEVICE_3.toString()));
    fanoutService.processMessageCreated(envelope);

    // Then: every recipient device has exactly one PENDING receipt
    long receiptCount =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM receipts WHERE conversation_id = ? AND status = 'PENDING'",
            Long.class,
            CONVERSATION_ID);
    assertThat(receiptCount).as("exactly one PENDING receipt per device").isEqualTo(3);

    // And: each device is distinct (no duplicates on same device)
    long distinctDevices =
        jdbc.queryForObject(
            "SELECT COUNT(DISTINCT device_id) FROM receipts "
                + "WHERE conversation_id = ? AND message_seq = ?",
            Long.class,
            CONVERSATION_ID,
            1L);
    assertThat(distinctDevices).as("each device appears once").isEqualTo(3);

    // And: checkpoint is marked completed
    Boolean completed =
        jdbc.queryForObject(
            "SELECT completed FROM fanout_checkpoints "
                + "WHERE conversation_id = ? AND message_seq = ?",
            Boolean.class,
            CONVERSATION_ID,
            1L);
    assertThat(completed).isTrue();

    // And: no message.status events emitted by fanout (criterion 3)
    assertThat(countOutboxEvents("message.status"))
        .as("fanout must not emit message.status events")
        .isZero();
  }

  @Test
  void resumedFanoutEmitsFanoutResumedEventWithCheckpointDetails() throws Exception {
    // Given: checkpoint at device 1
    ensureConversationAndMembers();
    seedCheckpoint(CONVERSATION_ID, 1L, RECIPIENT_DEVICE_1, false);

    // When: reprocessing
    fanoutService.processMessageCreated(
        createEventEnvelope(
            List.of(RECIPIENT_DEVICE_1.toString(), RECIPIENT_DEVICE_2.toString())));

    // Then: exactly one fanout.resumed.v1 event in outbox
    assertThat(countOutboxEvents("fanout.resumed")).isOne();

    // And: its payload contains the checkpoint details
    List<JsonNode> payloads = parseOutboxPayloads("fanout.resumed");
    JsonNode event = payloads.get(0);
    JsonNode p = event.get("payload");
    assertThat(p.get("conversationId").asText()).isEqualTo(CONVERSATION_ID.toString());
    assertThat(p.get("messageSeq").asLong()).isEqualTo(1L);
    assertThat(p.get("lastProcessedDeviceId").asText()).isEqualTo(RECIPIENT_DEVICE_1.toString());
    assertThat(p.get("resumedAt").asText()).isNotBlank();
  }

  @Test
  void cleanFanoutDoesNotEmitFanoutResumedEvent() {
    // Given: no checkpoint (first run)
    ensureConversationAndMembers();

    // When: processing the event
    fanoutService.processMessageCreated(
        createEventEnvelope(
            List.of(RECIPIENT_DEVICE_1.toString(), RECIPIENT_DEVICE_2.toString())));

    // Then: no fanout.resumed.v1 event
    assertThat(countOutboxEvents("fanout.resumed")).isZero();

    // And: receipts created for all devices
    long receiptCount =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM receipts WHERE conversation_id = ? AND status = 'PENDING'",
            Long.class,
            CONVERSATION_ID);
    assertThat(receiptCount).isEqualTo(2);

    // When: same event is processed again (simulates Kafka redelivery after completion)
    fanoutService.processMessageCreated(
        createEventEnvelope(
            List.of(RECIPIENT_DEVICE_1.toString(), RECIPIENT_DEVICE_2.toString())));

    // Then: still no fanout.resumed event (fanout already completed)
    assertThat(countOutboxEvents("fanout.resumed")).isZero();

    // And: receipt count unchanged (idempotent)
    receiptCount =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM receipts WHERE conversation_id = ? AND status = 'PENDING'",
            Long.class,
            CONVERSATION_ID);
    assertThat(receiptCount).isEqualTo(2);
  }

  @Test
  void reprocessedFanoutDoesNotEmitDuplicateStatusEvents() throws Exception {
    // Given: a pre-existing message.status outbox row (derived status from before the crash)
    ensureConversationAndMembers();
    UUID existingEventId = UUID.randomUUID();
    String statusPayload =
        "{\"eventId\":\""
            + existingEventId
            + "\",\"type\":\"message.status\",\"version\":1,"
            + "\"occurredAt\":\"2026-12-13T10:00:00Z\",\"producer\":\"message-service\","
            + "\"correlationId\":\"corr-old\",\"conversationId\":\""
            + CONVERSATION_ID
            + "\",\"payload\":{\"userId\":\""
            + SENDER_USER_ID
            + "\",\"triggeringDeviceId\":\""
            + RECIPIENT_DEVICE_1
            + "\",\"conversationId\":\""
            + CONVERSATION_ID
            + "\",\"messageSeq\":1,\"previousStatus\":\"PENDING\","
            + "\"newStatus\":\"DELIVERED\",\"deviceStatuses\":[{\"deviceId\":\""
            + RECIPIENT_DEVICE_1
            + "\",\"status\":\"DELIVERED\"}]}}";
    jdbc.update(
        "INSERT INTO outbox (event_id, event_type, version, aggregate_id, partition_key, "
            + "payload, headers) "
            + "VALUES (?, 'message.status', 1, ?, ?, ?::jsonb, '{}'::jsonb)",
        existingEventId,
        CONVERSATION_ID,
        CONVERSATION_ID.toString(),
        statusPayload);
    assertThat(countOutboxEvents("message.status")).isOne();

    // And: a checkpoint at device 1 (simulating mid-fanout crash)
    seedCheckpoint(CONVERSATION_ID, 1L, RECIPIENT_DEVICE_1, false);

    // When: reprocessing the event (restart)
    fanoutService.processMessageCreated(
        createEventEnvelope(
            List.of(RECIPIENT_DEVICE_1.toString(), RECIPIENT_DEVICE_2.toString())));

    // Then: message.status count unchanged (no duplicate status events emitted)
    assertThat(countOutboxEvents("message.status"))
        .as("fanout reprocessing must not emit duplicate status events")
        .isOne();

    // And: receipts still exactly one per device
    long receiptCount =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM receipts WHERE conversation_id = ? AND status = 'PENDING'",
            Long.class,
            CONVERSATION_ID);
    assertThat(receiptCount).isEqualTo(2);
  }
}
