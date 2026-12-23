package io.phoenixseal.message;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.contracts.event.EventEnvelope;
import io.phoenixseal.contracts.event.MessageCreatedV1;
import io.phoenixseal.contracts.message.Envelope;
import io.phoenixseal.contracts.message.MessagePage;
import io.phoenixseal.contracts.message.MessageView;
import io.phoenixseal.contracts.message.RetentionRunResult;
import io.phoenixseal.contracts.message.SendMessageRequest;
import io.phoenixseal.contracts.message.SendMessageResponse;
import io.phoenixseal.contracts.problem.Problem;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.Driver;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Integration tests for the send and history contracts against a real Postgres running the real
 * Flyway migrations. Covers the one-transaction send (sequence + insert + outbox row), idempotency
 * replay/conflict, and keyset-paged history with caller-device envelopes only. Each method starts
 * from an empty message table so tests are independent of execution order.
 *
 * <p>PostgreSQL is started directly via the Podman CLI rather than through Testcontainers'
 * {@code @Container} support. Testcontainers 1.21.4 always starts its Ryuk container reaper
 * ({@code DockerClientFactory.client()}-&gt;{@code ResourceReaper.init()}), and Ryuk's log-message
 * wait strategy cannot succeed under Podman on Windows because Podman's TCP Docker API does not
 * surface container logs through the hijacked logs endpoint. Using the Podman CLI directly avoids
 * Ryuk entirely.
 *
 * <p>Before running this test, set {@code DOCKER_HOST=tcp://localhost:2375} so any Docker client
 * can find the Podman engine exposing its Docker-compatible API on localhost:2375. The test itself
 * shells out to the {@code podman} CLI, which locates the engine through its normal configuration.
 */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {
      "phoenixseal.dev.jwt.secret=test-secret",
      "phoenixseal.dev.seed=false",
      "spring.flyway.enabled=true"
    })
class MessageServiceIntegrationTest {

  private static final String POSTGRES_IMAGE = "postgres:16-alpine";
  private static final String POSTGRES_DB = "message_db";
  private static final String POSTGRES_USER = "phoenixseal";
  private static final String POSTGRES_PASSWORD = "phoenixseal";
  private static final String CONTAINER_NAME = "message-integration-postgres";

  private static final String REDPANDA_IMAGE = "docker.io/redpandadata/redpanda:v24.3.7";
  private static final String REDPANDA_CONTAINER_NAME = "message-integration-redpanda";

  private static String jdbcUrl;
  private static javax.sql.DataSource dataSource;
  private static String kafkaBootstrapServers;

  static {
    try {
      // Remove any leftover containers from a previous run
      runPodman("rm", "-f", CONTAINER_NAME);
      runPodman("rm", "-f", REDPANDA_CONTAINER_NAME);

      // Start PostgreSQL with a random host port mapped to 5432 inside the container
      String runOutput =
          runPodman(
              "run",
              "-d",
              "--name",
              CONTAINER_NAME,
              "-e",
              "POSTGRES_DB=" + POSTGRES_DB,
              "-e",
              "POSTGRES_USER=" + POSTGRES_USER,
              "-e",
              "POSTGRES_PASSWORD=" + POSTGRES_PASSWORD,
              "-P",
              POSTGRES_IMAGE);
      runOutput.trim();

      // Discover the host port mapped to container port 5432
      String portOutput = runPodman("port", CONTAINER_NAME, "5432/tcp");
      String hostPort = portOutput.trim().split(":")[1];
      jdbcUrl = "jdbc:postgresql://localhost:" + hostPort + "/" + POSTGRES_DB;

      // Wait for PostgreSQL to accept connections
      waitForPostgres(hostPort);

      // Start Redpanda with fixed port 9092 for Kafka API
      runPodman(
          "run",
          "-d",
          "--name",
          REDPANDA_CONTAINER_NAME,
          "-p",
          "9092:9092",
          "-p",
          "9644:9644",
          REDPANDA_IMAGE,
          "redpanda",
          "start",
          "--overprovisioned",
          "--smp=1",
          "--memory=1G",
          "--reserve-memory=0M",
          "--node-id=0",
          "--check=false",
          "--kafka-addr=PLAINTEXT://0.0.0.0:29092,OUTSIDE://0.0.0.0:9092",
          "--advertise-kafka-addr=PLAINTEXT://redpanda:29092,OUTSIDE://localhost:9092");

      // Wait for Redpanda to accept connections
      waitForRedpanda();
      kafkaBootstrapServers = "localhost:9092";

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
        socket.connect(new java.net.InetSocketAddress("localhost", 9092), 1000);
        return;
      } catch (IOException ignored) {
        // Redpanda not yet accepting connections; retry below
      }
      Thread.sleep(500);
    }
    throw new IllegalStateException("Redpanda did not become ready in time");
  }

  private static String runPodman(String... args) throws Exception {
    java.util.List<String> cmd = new java.util.ArrayList<>();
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
      runPodman("stop", CONTAINER_NAME);
    } catch (Exception ignored) {
      // Best-effort stop; container may already be gone
    }
    try {
      runPodman("rm", CONTAINER_NAME);
    } catch (Exception ignored) {
      // Best-effort remove; container may already be gone
    }
    try {
      runPodman("stop", REDPANDA_CONTAINER_NAME);
    } catch (Exception ignored) {
      // Best-effort stop; container may already be gone
    }
    try {
      runPodman("rm", REDPANDA_CONTAINER_NAME);
    } catch (Exception ignored) {
      // Best-effort remove; container may already be gone
    }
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

  @DynamicPropertySource
  static void datasourceProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", () -> jdbcUrl);
    registry.add("spring.datasource.username", () -> POSTGRES_USER);
    registry.add("spring.datasource.password", () -> POSTGRES_PASSWORD);
    registry.add("spring.kafka.bootstrap-servers", () -> kafkaBootstrapServers);
  }

  @LocalServerPort private int port;

  @Autowired private KafkaTemplate<String, String> kafkaTemplate;

  @Autowired private io.phoenixseal.message.service.RetentionChunkWriter retentionChunkWriter;

  private final HttpClient http = HttpClient.newHttpClient();
  private final ObjectMapper mapper = new ObjectMapper();
  private final JdbcTemplate jdbc;

  MessageServiceIntegrationTest() {
    this.jdbc = new JdbcTemplate(testDataSource());
  }

  static javax.sql.DataSource testDataSource() {
    if (dataSource == null) {
      dataSource =
          DataSourceBuilder.create()
              .driverClassName(Driver.class.getName())
              .url(jdbcUrl)
              .username(POSTGRES_USER)
              .password(POSTGRES_PASSWORD)
              .build();
    }
    return dataSource;
  }

  @BeforeEach
  void resetMessageTables() {
    jdbc.execute("DELETE FROM outbox");
    jdbc.execute("DELETE FROM messages");
    jdbc.execute("DELETE FROM conversation_sequences");
    jdbc.execute("DELETE FROM conversation_retention_policy");
    jdbc.execute("DELETE FROM conversation_member_ref");
    jdbc.execute("DELETE FROM conversation_ref");
    // The retention-broker tests use a dedicated conversation so their broker events never
    // interleave with the deletion events every other test emits for CONVERSATION.
    jdbc.update("DELETE FROM conversation_ref WHERE conversation_id = ?", TEST_CONVERSATION);
    jdbc.update(
        "INSERT INTO conversation_ref (conversation_id, created_at) VALUES (?, now()) "
            + "ON CONFLICT (conversation_id) DO NOTHING",
        CONVERSATION);
    jdbc.update(
        "INSERT INTO conversation_member_ref (conversation_id, user_id) VALUES (?, ?), (?, ?) "
            + "ON CONFLICT (conversation_id, user_id) DO NOTHING",
        CONVERSATION,
        USER_11,
        CONVERSATION,
        USER_21);
    jdbc.update(
        "INSERT INTO conversation_sequences (conversation_id, last_seq) VALUES (?, 0) "
            + "ON CONFLICT (conversation_id) DO NOTHING",
        CONVERSATION);
  }

  private static final String SECRET = "test-secret";

  // Dev seed conversation and members (see DevSeedData). USER_11 owns DEVICE_111 and
  // DEVICE_112; USER_21 owns DEVICE_211. Both users are members of CONVERSATION.
  private static final UUID CONVERSATION = UUID.fromString("00000000-0000-4000-8000-000000000001");
  private static final UUID CONVERSATION_2 =
      UUID.fromString("00000000-0000-4000-8000-000000000002");
  private static final UUID CONVERSATION_3 =
      UUID.fromString("00000000-0000-4000-8000-000000000003");
  private static final UUID TEST_CONVERSATION =
      UUID.fromString("ffffffff-ffff-4fff-8fff-ffffffffffff");
  private static final UUID USER_11 = UUID.fromString("00000000-0000-4000-8000-000000000011");
  private static final UUID DEVICE_111 = UUID.fromString("00000000-0000-4000-8000-000000000111");
  private static final UUID DEVICE_112 = UUID.fromString("00000000-0000-4000-8000-000000000112");
  private static final UUID USER_21 = UUID.fromString("00000000-0000-4000-8000-000000000021");
  private static final UUID DEVICE_211 = UUID.fromString("00000000-0000-4000-8000-000000000211");
  private static final UUID USER_31 =
      UUID.fromString("00000000-0000-4000-8000-000000000031"); // not a member

  private String jwt(UUID sub, UUID deviceId) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      String header =
          b64url("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
      long exp = Instant.now().getEpochSecond() + 3600;
      String payload =
          b64url(
              ("{\"sub\":\""
                      + sub
                      + "\",\"dev\":\""
                      + deviceId
                      + "\",\"iss\":\"phoenixseal-dev\",\"exp\":"
                      + exp
                      + "}")
                  .getBytes(StandardCharsets.UTF_8));
      byte[] sig = mac.doFinal((header + "." + payload).getBytes(StandardCharsets.UTF_8));
      return header + "." + payload + "." + b64url(sig);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static String b64url(byte[] bytes) {
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  private SendMessageRequest sendRequest(String clientMessageId, String recipientDeviceId) {
    return sendRequest(CONVERSATION, clientMessageId, recipientDeviceId);
  }

  private SendMessageRequest sendRequest(
      UUID conversationId, String clientMessageId, String recipientDeviceId) {
    SendMessageRequest send = new SendMessageRequest();
    send.setConversationId(conversationId);
    send.setClientMessageId(clientMessageId);
    Envelope envelope = new Envelope();
    envelope.setRecipientDeviceId(UUID.fromString(recipientDeviceId));
    envelope.setCiphertext(
        Base64.getEncoder().encodeToString("ciphertext-bytes".getBytes(StandardCharsets.UTF_8)));
    envelope.setKeyMetadata(Map.of("scheme", "signal-v1"));
    send.setEnvelopes(List.of(envelope));
    return send;
  }

  private static class Response {
    private final int status;
    private final String body;
    private final Map<String, List<String>> headers;

    Response(int status, String body, Map<String, List<String>> headers) {
      this.status = status;
      this.body = body;
      this.headers = headers;
    }
  }

  private Response post(String clientMessageId, String recipientDeviceId, String idempotencyKey)
      throws IOException, InterruptedException {
    return post(CONVERSATION, clientMessageId, recipientDeviceId, idempotencyKey);
  }

  private Response post(
      UUID conversationId,
      String clientMessageId,
      String recipientDeviceId,
      String idempotencyKey)
      throws IOException, InterruptedException {
    return postRaw(
        mapper.writeValueAsString(
            sendRequest(conversationId, clientMessageId, recipientDeviceId)),
        jwt(USER_11, DEVICE_111),
        idempotencyKey);
  }

  private Response postRaw(String body, String token, String idempotencyKey)
      throws IOException, InterruptedException {
    HttpRequest.Builder builder =
        HttpRequest.newBuilder()
            .uri(URI.create("http://localhost:" + port + "/api/v1/messages"))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer " + token)
            .header("X-Correlation-ID", "0123456789abcdef0123456789abcdef")
            .POST(HttpRequest.BodyPublishers.ofString(body));
    if (idempotencyKey != null) {
      builder.header("Idempotency-Key", idempotencyKey);
    }
    HttpResponse<String> response =
        http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    return new Response(response.statusCode(), response.body(), response.headers().map());
  }

  private Response get(String uriTemplate, Object... vars)
      throws IOException, InterruptedException {
    return get(DEVICE_111, uriTemplate, vars);
  }

  private Response get(UUID deviceId, String uriTemplate, Object... vars)
      throws IOException, InterruptedException {
    HttpRequest.Builder builder =
        HttpRequest.newBuilder()
            .uri(URI.create("http://localhost:" + port + uriTemplate.formatted(vars)))
            .header("Authorization", "Bearer " + jwt(USER_11, deviceId))
            .GET();
    HttpResponse<String> response =
        http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    return new Response(response.statusCode(), response.body(), response.headers().map());
  }

  private MessagePage history(UUID deviceId, Integer beforeSeq, Integer afterSeq) throws Exception {
    StringBuilder url =
        new StringBuilder("/api/v1/conversations/%s/messages".formatted(CONVERSATION));
    boolean first = true;
    if (beforeSeq != null) {
      url.append(first ? "?beforeSeq=" : "&beforeSeq=").append(beforeSeq);
      first = false;
    }
    if (afterSeq != null) {
      url.append(first ? "?afterSeq=" : "&afterSeq=").append(afterSeq);
    }
    return mapper.readValue(get(deviceId, url.toString(), new Object[0]).body, MessagePage.class);
  }

  private long messageCount() throws Exception {
    return jdbc.queryForObject("SELECT COUNT(*) FROM messages", Long.class);
  }

  private long outboxCount() throws Exception {
    return jdbc.queryForObject("SELECT COUNT(*) FROM outbox", Long.class);
  }

  private void ensureConversation(UUID conversationId) {
    jdbc.update(
        "INSERT INTO conversation_ref (conversation_id, created_at) VALUES (?, now()) "
            + "ON CONFLICT (conversation_id) DO NOTHING",
        conversationId);
    jdbc.update(
        "INSERT INTO conversation_member_ref (conversation_id, user_id) VALUES (?, ?), (?, ?) "
            + "ON CONFLICT (conversation_id, user_id) DO NOTHING",
        conversationId,
        USER_11,
        conversationId,
        USER_21);
    jdbc.update(
        "INSERT INTO conversation_sequences (conversation_id, last_seq) VALUES (?, 0) "
            + "ON CONFLICT (conversation_id) DO NOTHING",
        conversationId);
  }

  private UUID insertStoredMessage(
      UUID conversationId,
      long seq,
      Instant createdAt,
      String retentionType,
      Integer ttlDays,
      Integer maxMessages,
      Instant policyFrom) {
    UUID messageId = UUID.randomUUID();
    String envelopes =
        "[{\"recipientDeviceId\":\""
            + DEVICE_211
            + "\",\"ciphertext\":\"Y2lwaGVy\",\"keyMetadata\":{\"scheme\":\"signal-v1\"}}]";
    jdbc.update(
        connection -> {
          java.sql.PreparedStatement ps =
              connection.prepareStatement(
                  "INSERT INTO messages (message_id, conversation_id, seq, sender_user_id,"
                      + " sender_device_id, client_message_id, content_type, envelopes,"
                      + " request_hash, created_at, retention_type, retention_ttl_days,"
                      + " retention_max_messages, retention_policy_from)"
                      + " VALUES (?, ?, ?, ?, ?, ?, 'CIPHERTEXT', ?::jsonb, ?, ?, ?, ?, ?, ?)");
          ps.setObject(1, messageId);
          ps.setObject(2, conversationId);
          ps.setLong(3, seq);
          ps.setObject(4, USER_11);
          ps.setObject(5, DEVICE_111);
          ps.setString(6, "ret-" + UUID.randomUUID());
          ps.setString(7, envelopes);
          ps.setString(8, "a".repeat(64));
          ps.setTimestamp(9, java.sql.Timestamp.from(createdAt));
          ps.setString(10, retentionType);
          setNullableInt(ps, 11, ttlDays);
          setNullableInt(ps, 12, maxMessages);
          if (policyFrom == null) {
            ps.setNull(13, java.sql.Types.TIMESTAMP);
          } else {
            ps.setTimestamp(13, java.sql.Timestamp.from(policyFrom));
          }
          return ps;
        });
    return messageId;
  }

  private static void setNullableInt(
      java.sql.PreparedStatement statement, int index, Integer value) throws java.sql.SQLException {
    if (value == null) {
      statement.setNull(index, java.sql.Types.INTEGER);
    } else {
      statement.setInt(index, value);
    }
  }

  private void upsertProjection(UUID conversationId, String type, Integer ttlDays, Integer max) {
    jdbc.update(
        connection -> {
          java.sql.PreparedStatement ps =
              connection.prepareStatement(
                  "INSERT INTO conversation_retention_policy (conversation_id, retention_type,"
                      + " retention_ttl_days, retention_max_messages, policy_from, updated_at)"
                      + " VALUES (?, ?, ?, ?, now(), now())"
                      + " ON CONFLICT (conversation_id) DO UPDATE SET"
                      + " retention_type = EXCLUDED.retention_type,"
                      + " retention_ttl_days = EXCLUDED.retention_ttl_days,"
                      + " retention_max_messages = EXCLUDED.retention_max_messages,"
                      + " updated_at = now()");
          ps.setObject(1, conversationId);
          ps.setString(2, type);
          setNullableInt(ps, 3, ttlDays);
          setNullableInt(ps, 4, max);
          return ps;
        });
  }

  private Response runRetentionInternal(UUID conversationId) throws Exception {
    String body =
        conversationId == null ? "{}" : "{\"conversationId\":\"" + conversationId + "\"}";
    HttpRequest request =
        HttpRequest.newBuilder()
            .uri(URI.create("http://localhost:" + port + "/internal/retention/run"))
            .header("Content-Type", "application/json")
            .header("X-Internal-Requester", "retention-worker")
            .header("X-Correlation-ID", "0123456789abcdef0123456789abcdef")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build();
    HttpResponse<String> response =
        http.send(request, HttpResponse.BodyHandlers.ofString());
    return new Response(response.statusCode(), response.body(), response.headers().map());
  }

  private RetentionRunResult parseRun(Response response) throws Exception {
    return mapper.readValue(response.body, RetentionRunResult.class);
  }

  private List<Long> remainingSeqs(UUID conversationId) {
    return jdbc.queryForList(
        "SELECT seq FROM messages WHERE conversation_id = ? ORDER BY seq",
        Long.class,
        conversationId);
  }

  private List<JsonNode> deletedPayloads() throws Exception {
    List<String> payloads =
        jdbc.queryForList(
            "SELECT payload::text FROM outbox WHERE event_type = 'message.deleted' ORDER BY id",
            String.class);
    List<JsonNode> parsed = new ArrayList<>();
    for (String payload : payloads) {
      parsed.add(mapper.readTree(payload));
    }
    return parsed;
  }

  private long deletedOutboxCount() throws Exception {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM outbox WHERE event_type = 'message.deleted'", Long.class);
  }

  @Test
  void sendAllocatesSeqAndWritesOutboxRowInOneTransaction() throws Exception {
    Response response = post("msg-1", "00000000-0000-4000-8000-000000000211", null);
    assertThat(response.status).isEqualTo(201);
    SendMessageResponse created = mapper.readValue(response.body, SendMessageResponse.class);
    assertThat(created.getMessageId()).isNotNull();
    assertThat(created.getConversationId()).isEqualTo(CONVERSATION);
    assertThat(created.getSeq()).isEqualTo(1L);
    assertThat(created.getClientMessageId()).isEqualTo("msg-1");
    assertThat(created.getContentType()).isEqualTo("CIPHERTEXT");
    assertThat(created.getCreatedAt())
        .matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3,6}Z");
    assertThat(header(response.headers, "X-Correlation-ID"))
        .containsExactly("0123456789abcdef0123456789abcdef");

    Map<String, Object> row =
        jdbc.queryForObject(
            "SELECT seq, content_type, request_hash FROM messages WHERE message_id = ?",
            (rs, rn) ->
                Map.of(
                    "seq",
                    rs.getLong("seq"),
                    "content_type",
                    rs.getString("content_type"),
                    "request_hash",
                    rs.getString("request_hash")),
            created.getMessageId());
    assertThat(row.get("seq")).isEqualTo(1L);
    assertThat(row.get("content_type")).isEqualTo("CIPHERTEXT");
    assertThat((String) row.get("request_hash")).hasSize(64);

    Map<String, Object> outbox =
        jdbc.queryForObject(
            "SELECT event_type, version, payload, headers FROM outbox WHERE event_id = ?",
            (rs, rn) ->
                Map.of(
                    "event_type",
                    rs.getString("event_type"),
                    "version",
                    rs.getInt("version"),
                    "payload",
                    rs.getString("payload"),
                    "headers",
                    rs.getString("headers")),
            created.getMessageId());
    assertThat(outbox.get("event_type")).isEqualTo("message.created");
    assertThat(outbox.get("version")).isEqualTo(1);
    assertThat((String) outbox.get("payload")).contains(created.getMessageId().toString());
    assertThat((String) outbox.get("payload")).doesNotContain("ciphertext");
    assertThat((String) outbox.get("headers")).contains("0123456789abcdef0123456789abcdef");
  }

  @Test
  void replayIdenticalBodyReturnsOriginalWithoutAllocating() throws Exception {
    Response first = post("replay-msg", "00000000-0000-4000-8000-000000000211", null);
    assertThat(first.status).isEqualTo(201);

    Response replay =
        postRaw(
            mapper.writeValueAsString(
                sendRequest("replay-msg", "00000000-0000-4000-8000-000000000211")),
            jwt(USER_11, DEVICE_111),
            "replay-msg");
    assertThat(replay.status).isEqualTo(200);
    SendMessageResponse replayed = mapper.readValue(replay.body, SendMessageResponse.class);
    assertThat(replayed.getMessageId())
        .isEqualTo(mapper.readValue(first.body, SendMessageResponse.class).getMessageId());
    assertThat(replayed.getSeq()).isEqualTo(1L);
    assertThat(replayed.getCreatedAt())
        .isEqualTo(mapper.readValue(first.body, SendMessageResponse.class).getCreatedAt());

    assertThat(messageCount()).isEqualTo(1);
    assertThat(outboxCount()).isEqualTo(1);
  }

  @Test
  void replayDifferentBodyIs409AndWritesNothing() throws Exception {
    post("conflict-msg", "00000000-0000-4000-8000-000000000211", null);

    SendMessageRequest different =
        sendRequest("conflict-msg", "00000000-0000-4000-8000-000000000999");
    Response conflict =
        postRaw(mapper.writeValueAsString(different), jwt(USER_11, DEVICE_111), "conflict-msg");
    assertThat(conflict.status).isEqualTo(409);
    Problem problem = mapper.readValue(conflict.body, Problem.class);
    assertThat(problem.getCode()).isEqualTo("idempotency-conflict");
    assertThat(problem.getErrors()).isNullOrEmpty();

    assertThat(messageCount()).isEqualTo(1);
    assertThat(outboxCount()).isEqualTo(1);
  }

  @Test
  void idempotencyKeyMismatchIs400AndWritesNothing() throws Exception {
    Response response =
        postRaw(
            mapper.writeValueAsString(
                sendRequest("mismatch-msg", "00000000-0000-4000-8000-000000000211")),
            jwt(USER_11, DEVICE_111),
            "different-id");
    assertThat(response.status).isEqualTo(400);
    Problem problem = mapper.readValue(response.body, Problem.class);
    assertThat(problem.getCode()).isEqualTo("validation-failed");
    assertThat(messageCount()).isZero();
  }

  @Test
  void seqIsMonotonicAndGaplessPerConversation() {
    try {
      post("seq-1", "00000000-0000-4000-8000-000000000211", null);
      post("seq-2", "00000000-0000-4000-8000-000000000211", null);
      post("seq-3", "00000000-0000-4000-8000-000000000211", null);
    } catch (Exception e) {
      throw new RuntimeException(e);
    }

    List<Long> seqs =
        jdbc.queryForList(
            "SELECT seq FROM messages WHERE conversation_id = ? ORDER BY seq",
            Long.class,
            CONVERSATION);
    assertThat(seqs).containsExactly(1L, 2L, 3L);
  }

  @Test
  void historyReturnsCallerDeviceEnvelopeOnly() throws Exception {
    post("env-msg", "00000000-0000-4000-8000-000000000211", null);

    // The recipient device sees its own envelope.
    MessageView recipientView = history(DEVICE_211, null, null).getMessages().get(0);
    assertThat(recipientView.getSeq()).isEqualTo(1L);
    assertThat(recipientView.getEnvelope()).isNotNull();
    assertThat(recipientView.getEnvelope().getRecipientDeviceId()).isEqualTo(DEVICE_211);
    assertThat(recipientView.getEnvelope().getCiphertext()).isNotNull();

    // The sending device sees null for its own message.
    MessageView senderView = history(DEVICE_111, null, null).getMessages().get(0);
    assertThat(senderView.getEnvelope()).isNull();
  }

  @Test
  void historyIsKeysetPagedAscending() throws Exception {
    post("page-1", DEVICE_211.toString(), null);
    post("page-2", DEVICE_211.toString(), null);
    post("page-3", DEVICE_211.toString(), null);

    // Page forward: messages newer than seq 1 → seq 2, 3
    MessagePage afterOne = history(DEVICE_111, null, 1);
    assertThat(afterOne.getMessages()).extracting(MessageView::getSeq)
        .containsExactly(2L, 3L);
    assertThat(afterOne.isHasMore()).isFalse();
    assertThat(afterOne.getNextBeforeSeq()).isEqualTo(2L);
    assertThat(afterOne.getNextAfterSeq()).isEqualTo(3L);

    // Page backward: messages older than seq 3 → seq 1, 2
    MessagePage beforeThree = history(DEVICE_111, 3, null);
    assertThat(beforeThree.getMessages()).extracting(MessageView::getSeq)
        .containsExactly(1L, 2L);
    assertThat(beforeThree.isHasMore()).isFalse();
    assertThat(beforeThree.getNextBeforeSeq()).isEqualTo(1L);
    assertThat(beforeThree.getNextAfterSeq()).isEqualTo(2L);
  }

  @Test
  void historyLimitAbove100Is400() throws Exception {
    Response response = get("/api/v1/conversations/%s/messages?limit=101", CONVERSATION);
    assertThat(response.status).isEqualTo(400);
    Problem problem = mapper.readValue(response.body, Problem.class);
    assertThat(problem.getCode()).isEqualTo("validation-failed");
    assertThat(problem.getErrors()).isNotEmpty();
  }

  @Test
  void historyMutuallyExclusiveCursorsAndWaitRequiresCursor() throws Exception {
    Response both = get("/api/v1/conversations/%s/messages?beforeSeq=1&afterSeq=1", CONVERSATION);
    assertThat(both.status).isEqualTo(400);

    Response waitWithoutCursor = get("/api/v1/conversations/%s/messages?wait=5", CONVERSATION);
    assertThat(waitWithoutCursor.status).isEqualTo(400);

    Response beforeSeqZero = get("/api/v1/conversations/%s/messages?beforeSeq=0", CONVERSATION);
    assertThat(beforeSeqZero.status).isEqualTo(400);

    Response afterSeqNegative = get("/api/v1/conversations/%s/messages?afterSeq=-1", CONVERSATION);
    assertThat(afterSeqNegative.status).isEqualTo(400);

    Response limitZero = get("/api/v1/conversations/%s/messages?limit=0", CONVERSATION);
    assertThat(limitZero.status).isEqualTo(400);

    Response waitNegative =
        get("/api/v1/conversations/%s/messages?afterSeq=1&wait=-1", CONVERSATION);
    assertThat(waitNegative.status).isEqualTo(400);

    Response waitTooLarge =
        get("/api/v1/conversations/%s/messages?afterSeq=1&wait=31", CONVERSATION);
    assertThat(waitTooLarge.status).isEqualTo(400);
  }

  @Test
  void longPollHoldsUntilWaitExpiresAndEchoesCursor() throws Exception {
    Instant start = Instant.now();
    Response response = get("/api/v1/conversations/%s/messages?afterSeq=1&wait=2", CONVERSATION);
    Duration elapsed = Duration.between(start, Instant.now());
    assertThat(response.status).isEqualTo(200);
    MessagePage page = mapper.readValue(response.body, MessagePage.class);
    assertThat(page.getMessages()).isEmpty();
    assertThat(page.isHasMore()).isFalse();
    assertThat(page.getNextBeforeSeq()).isNull();
    assertThat(page.getNextAfterSeq()).isEqualTo(1L);
    assertThat(elapsed).isBetween(Duration.ofSeconds(1), Duration.ofSeconds(6));
  }

  @Test
  void unknownConversationIs404AndNonMemberIs403() throws Exception {
    Response unknown =
        get(
            "/api/v1/conversations/%s/messages",
            UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"));
    assertThat(unknown.status).isEqualTo(404);

    // Non-member sender: sub=USER_31 is not in conversation_member_ref.
    HttpRequest.Builder builder =
        HttpRequest.newBuilder()
            .uri(URI.create("http://localhost:" + port + "/api/v1/messages"))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer " + jwt(USER_31, DEVICE_211))
            .POST(
                HttpRequest.BodyPublishers.ofString(
                    mapper.writeValueAsString(
                        sendRequest("nonmember-msg", "00000000-0000-4000-8000-000000000211"))));
    HttpResponse<String> notMemberResponse =
        http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    assertThat(notMemberResponse.statusCode()).isEqualTo(403);
  }

  @Test
  void retentionTimeBasedExpiredIsDeletedOnceAndReRunIsNoOp() throws Exception {
    insertStoredMessage(
        CONVERSATION, 100L, Instant.now().minus(Duration.ofDays(8)), "TIME_BASED", 7, null, null);
    insertStoredMessage(
        CONVERSATION, 101L, Instant.now().minus(Duration.ofDays(6)), "TIME_BASED", 7, null, null);
    insertStoredMessage(
        CONVERSATION, 102L, Instant.now().minus(Duration.ofDays(30)), "DEFAULT", null, null, null);

    Response response = runRetentionInternal(CONVERSATION);

    assertThat(response.status).isEqualTo(200);
    assertThat(parseRun(response).getDeletedCount()).isEqualTo(1);
    assertThat(parseRun(response).getFailedCount()).isZero();
    assertThat(remainingSeqs(CONVERSATION)).containsExactly(101L, 102L);
    assertThat(deletedOutboxCount()).isEqualTo(1);

    JsonNode event = deletedPayloads().get(0);
    assertThat(event.get("type").asText()).isEqualTo("message.deleted");
    assertThat(event.get("version").asInt()).isEqualTo(1);
    JsonNode payload = event.get("payload");
    assertThat(payload.get("conversationId").asText()).isEqualTo(CONVERSATION.toString());
    assertThat(payload.get("messageSeq").asLong()).isEqualTo(100L);
    assertThat(payload.get("deletedAt").asText()).isNotBlank();
    assertThat(payload.get("reason").asText()).isEqualTo("RETENTION_EXPIRED");
    assertThat(payload.toString()).doesNotContain("ciphertext");

    Response rerun = runRetentionInternal(CONVERSATION);
    assertThat(rerun.status).isEqualTo(200);
    assertThat(parseRun(rerun).getDeletedCount()).isZero();
    assertThat(remainingSeqs(CONVERSATION)).containsExactly(101L, 102L);
    assertThat(deletedOutboxCount()).isEqualTo(1);
  }

  @Test
  void retentionMessageCountKeepsLatestFifty() throws Exception {
    for (long seq = 1; seq <= 75; seq++) {
      insertStoredMessage(
          CONVERSATION, seq, Instant.now().minusSeconds(seq), "MESSAGE_COUNT", null, 50, null);
    }

    Response response = runRetentionInternal(CONVERSATION);

    assertThat(response.status).isEqualTo(200);
    assertThat(parseRun(response).getDeletedCount()).isEqualTo(25);
    List<Long> remaining = remainingSeqs(CONVERSATION);
    assertThat(remaining).hasSize(50);
    assertThat(remaining.get(0)).isEqualTo(26L);
    assertThat(remaining.get(49)).isEqualTo(75L);
    assertThat(deletedOutboxCount()).isEqualTo(25);

    Response rerun = runRetentionInternal(CONVERSATION);
    assertThat(parseRun(rerun).getDeletedCount()).isZero();
    assertThat(deletedOutboxCount()).isEqualTo(25);
    assertThat(remainingSeqs(CONVERSATION)).hasSize(50);
  }

  @Test
  void retentionNonDeletingPoliciesAreUntouched() throws Exception {
    Instant ancient = Instant.now().minus(Duration.ofDays(400));
    insertStoredMessage(CONVERSATION, 1L, ancient, "DEFAULT", null, null, null);
    insertStoredMessage(CONVERSATION, 2L, ancient, "KEEP_FOREVER", null, null, null);
    insertStoredMessage(CONVERSATION, 3L, ancient, "SOMETHING_UNKNOWN", null, null, null);
    insertStoredMessage(CONVERSATION, 4L, ancient, "TIME_BASED", 0, null, null);
    insertStoredMessage(CONVERSATION, 5L, ancient, "MESSAGE_COUNT", null, 0, null);

    Response response = runRetentionInternal(null);

    assertThat(response.status).isEqualTo(200);
    assertThat(parseRun(response).getDeletedCount()).isZero();
    assertThat(remainingSeqs(CONVERSATION)).containsExactly(1L, 2L, 3L, 4L, 5L);
    assertThat(deletedOutboxCount()).isZero();
  }

  @Test
  void retentionPolicyChangeIsNotRetroactiveForTimeBased() throws Exception {
    ensureConversation(CONVERSATION_2);
    Instant fifteenDaysAgo = Instant.now().minus(Duration.ofDays(15));
    insertStoredMessage(CONVERSATION_2, 1L, fifteenDaysAgo, "TIME_BASED", 7, null, null);
    insertStoredMessage(CONVERSATION_2, 2L, fifteenDaysAgo, "TIME_BASED", 30, null, null);

    Response response = runRetentionInternal(CONVERSATION_2);

    assertThat(response.status).isEqualTo(200);
    assertThat(parseRun(response).getDeletedCount()).isEqualTo(1);
    assertThat(remainingSeqs(CONVERSATION_2)).containsExactly(2L);
  }

  @Test
  void retentionMessageCountGenerationsAreTrimmedIndependently() throws Exception {
    ensureConversation(CONVERSATION_3);
    Instant firstGenerationFrom = Instant.parse("2026-11-01T00:00:00Z");
    Instant secondGenerationFrom = Instant.parse("2026-11-10T00:00:00Z");
    for (long seq = 1; seq <= 60; seq++) {
      insertStoredMessage(
          CONVERSATION_3,
          seq,
          Instant.now().minusSeconds(seq),
          "MESSAGE_COUNT",
          null,
          50,
          firstGenerationFrom);
    }
    for (long seq = 61; seq <= 160; seq++) {
      insertStoredMessage(
          CONVERSATION_3,
          seq,
          Instant.now().minusSeconds(seq),
          "MESSAGE_COUNT",
          null,
          100,
          secondGenerationFrom);
    }

    Response response = runRetentionInternal(CONVERSATION_3);

    assertThat(response.status).isEqualTo(200);
    assertThat(parseRun(response).getDeletedCount()).isEqualTo(10);
    List<Long> remaining = remainingSeqs(CONVERSATION_3);
    assertThat(remaining).hasSize(150);
    assertThat(remaining.get(0)).isEqualTo(11L);
    assertThat(remaining.get(149)).isEqualTo(160L);
    assertThat(deletedOutboxCount()).isEqualTo(10);
  }

  @Test
  void sendSnapshotsProjectedPolicyAndDefaultsWhenMissing() throws Exception {
    upsertProjection(CONVERSATION, "TIME_BASED", 7, null);
    assertThat(post("snap-1", DEVICE_211.toString(), null).status).isEqualTo(201);
    assertThat(snapshotOf("snap-1")).containsEntry("retention_type", "TIME_BASED");
    assertThat(snapshotOf("snap-1").get("retention_ttl_days")).isEqualTo(7);
    assertThat(snapshotOf("snap-1").get("retention_max_messages")).isNull();

    upsertProjection(CONVERSATION, "TIME_BASED", 30, null);
    assertThat(post("snap-2", DEVICE_211.toString(), null).status).isEqualTo(201);
    assertThat(snapshotOf("snap-2").get("retention_ttl_days")).isEqualTo(30);

    jdbc.execute("DELETE FROM conversation_retention_policy");
    assertThat(post("snap-3", DEVICE_211.toString(), null).status).isEqualTo(201);
    assertThat(snapshotOf("snap-3")).containsEntry("retention_type", "DEFAULT");
    assertThat(snapshotOf("snap-3").get("retention_ttl_days")).isNull();

    upsertProjection(CONVERSATION, "MESSAGE_COUNT", null, 100);
    assertThat(post("snap-4", DEVICE_211.toString(), null).status).isEqualTo(201);
    assertThat(snapshotOf("snap-4")).containsEntry("retention_type", "MESSAGE_COUNT");
    assertThat(snapshotOf("snap-4").get("retention_max_messages")).isEqualTo(100);
    assertThat(snapshotOf("snap-4").get("retention_ttl_days")).isNull();
  }

  @Test
  void retentionUnknownConversationIsZeroAndNoError() throws Exception {
    Response response =
        runRetentionInternal(UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"));

    assertThat(response.status).isEqualTo(200);
    assertThat(parseRun(response).getDeletedCount()).isZero();
    assertThat(parseRun(response).getFailedCount()).isZero();
    assertThat(deletedOutboxCount()).isZero();
  }

  @Test
  void retentionNullScopeDiscoversDeletableConversations() throws Exception {
    ensureConversation(CONVERSATION_2);
    insertStoredMessage(
        CONVERSATION,
        1L,
        Instant.now().minus(Duration.ofDays(8)),
        "TIME_BASED",
        7,
        null,
        null);
    for (long seq = 1; seq <= 55; seq++) {
      insertStoredMessage(
          CONVERSATION_2, seq, Instant.now().minusSeconds(seq), "MESSAGE_COUNT", null, 50, null);
    }

    Response response = runRetentionInternal(null);

    assertThat(response.status).isEqualTo(200);
    assertThat(parseRun(response).getDeletedCount()).isEqualTo(6);
    assertThat(remainingSeqs(CONVERSATION)).isEmpty();
    assertThat(remainingSeqs(CONVERSATION_2)).hasSize(50);
    assertThat(remainingSeqs(CONVERSATION_2).get(0)).isEqualTo(6L);
    assertThat(deletedOutboxCount()).isEqualTo(6);
  }

  @Test
  void retentionReusedCountLimitAfterInterveningChangeKeepsGenerationsSeparate()
      throws Exception {
    ensureConversation(CONVERSATION_3);
    Instant firstFrom = Instant.parse("2026-11-01T00:00:00Z");
    Instant secondFrom = Instant.parse("2026-11-10T00:00:00Z");
    Instant thirdFrom = Instant.parse("2026-11-20T00:00:00Z");
    for (long seq = 1; seq <= 60; seq++) {
      insertStoredMessage(
          CONVERSATION_3,
          seq,
          Instant.now().minusSeconds(seq),
          "MESSAGE_COUNT",
          null,
          50,
          firstFrom);
    }
    for (long seq = 61; seq <= 160; seq++) {
      insertStoredMessage(
          CONVERSATION_3,
          seq,
          Instant.now().minusSeconds(seq),
          "MESSAGE_COUNT",
          null,
          100,
          secondFrom);
    }
    for (long seq = 161; seq <= 170; seq++) {
      insertStoredMessage(
          CONVERSATION_3,
          seq,
          Instant.now().minusSeconds(seq),
          "MESSAGE_COUNT",
          null,
          50,
          thirdFrom);
    }

    Response response = runRetentionInternal(CONVERSATION_3);

    assertThat(response.status).isEqualTo(200);
    assertThat(parseRun(response).getDeletedCount()).isEqualTo(10);
    List<Long> remaining = remainingSeqs(CONVERSATION_3);
    assertThat(remaining).hasSize(160);
    assertThat(remaining.get(0)).isEqualTo(11L);
    assertThat(remaining.get(159)).isEqualTo(170L);
    assertThat(deletedOutboxCount()).isEqualTo(10);
  }

  @Test
  void retentionPolicyEventReachesProjectionAndNextSendSnapshotsIt() throws Exception {
    // Dedicated conversation: a straggler record from an earlier republish round may land after
    // this method returns, and confining it to a conversation no other test reads keeps the
    // late upsert from leaking into another test's state.
    UUID liveConversation = UUID.randomUUID();
    ensureConversation(liveConversation);
    String occurredAt = "2026-12-13T02:00:00.000Z";
    String event =
        "{\"eventId\":\"11111111-1111-4111-8111-111111111111\","
            + "\"type\":\"conversation.retention.updated\",\"version\":1,"
            + "\"occurredAt\":\""
            + occurredAt
            + "\",\"producer\":\"conversation-service\","
            + "\"correlationId\":\"corr-kafka-1\",\"conversationId\":\""
            + liveConversation
            + "\",\"payload\":{\"conversationId\":\""
            + liveConversation
            + "\",\"retentionPolicy\":{\"type\":\"TIME_BASED\","
            + "\"retentionType\":\"TIME_BASED\",\"ttlDays\":9}}}";
    // Publish on the topic conversation-service actually uses (unprefixed canonical name; its
    // live config runs an empty topic prefix). The projection must arrive via the real Kafka
    // listener, not a direct insert.
    Map<String, Object> projection = null;
    for (int round = 0; round < 10 && projection == null; round++) {
      kafkaTemplate
          .send("conversation.retention.updated.v1", liveConversation.toString(), event)
          .get(10, TimeUnit.SECONDS);
      for (int attempt = 0; attempt < 10 && projection == null; attempt++) {
        try {
          projection =
              jdbc.queryForObject(
                  "SELECT retention_type, retention_ttl_days FROM conversation_retention_policy"
                      + " WHERE conversation_id = ?",
                  (rs, rn) -> {
                    Map<String, Object> row = new HashMap<>();
                    row.put("retention_type", rs.getString("retention_type"));
                    row.put("retention_ttl_days", rs.getObject("retention_ttl_days"));
                    return row;
                  },
                  liveConversation);
        } catch (EmptyResultDataAccessException e) {
          Thread.sleep(100);
        }
      }
    }

    assertThat(projection).isNotNull();
    assertThat(projection.get("retention_type")).isEqualTo("TIME_BASED");
    assertThat(projection.get("retention_ttl_days")).isEqualTo(9);

    // The next message sent snapshots the projected policy on its row.
    assertThat(post(liveConversation, "snap-live-1", DEVICE_211.toString(), null).status)
        .isEqualTo(201);
    Map<String, Object> snapshot = snapshotOf("snap-live-1");
    assertThat(snapshot).containsEntry("retention_type", "TIME_BASED");
    assertThat(snapshot.get("retention_ttl_days")).isEqualTo(9);
  }

  @Test
  void chunkWriterOutboxFailureRollsBackDeletion() {
    UUID messageId =
        insertStoredMessage(
            CONVERSATION,
            1L,
            Instant.now().minus(Duration.ofDays(8)),
            "TIME_BASED",
            7,
            null,
            null);
    UUID deterministicEventId =
        UUID.nameUUIDFromBytes(
            ("message.deleted:" + messageId).getBytes(StandardCharsets.UTF_8));
    jdbc.update(
        "INSERT INTO outbox (event_id, event_type, version, aggregate_id, partition_key,"
            + " payload, headers) VALUES (?, 'message.deleted', 1, ?, ?, '{}'::jsonb, '{}'::jsonb)",
        deterministicEventId,
        CONVERSATION,
        CONVERSATION.toString());

    assertThatThrownBy(
            () ->
                retentionChunkWriter.deleteTimeBasedChunk(
                    CONVERSATION, Instant.now(), 500, "corr-rollback"))
        .isInstanceOf(RuntimeException.class);
    assertThat(remainingSeqs(CONVERSATION)).containsExactly(1L);

    jdbc.update("DELETE FROM outbox WHERE event_id = ?", deterministicEventId);
    var chunk =
        retentionChunkWriter.deleteTimeBasedChunk(
            CONVERSATION, Instant.now(), 500, "corr-rollback");
    assertThat(chunk.deletedCount()).isEqualTo(1);
    assertThat(remainingSeqs(CONVERSATION)).isEmpty();
  }

  @Test
  void chunkWriterExpiryBoundaryIsExclusiveAndChunksProgress() throws Exception {
    Instant storedAt = Instant.parse("2026-12-01T10:00:00Z");
    for (long seq = 1; seq <= 3; seq++) {
      insertStoredMessage(CONVERSATION, seq, storedAt, "TIME_BASED", 7, null, null);
    }

    var atBoundary =
        retentionChunkWriter.deleteTimeBasedChunk(
            CONVERSATION, storedAt.plus(Duration.ofDays(7)), 2, "corr-boundary");
    assertThat(atBoundary.deletedCount()).isZero();
    assertThat(remainingSeqs(CONVERSATION)).containsExactly(1L, 2L, 3L);

    Instant justPast = storedAt.plus(Duration.ofDays(7)).plusSeconds(1);
    var firstChunk = retentionChunkWriter.deleteTimeBasedChunk(CONVERSATION, justPast, 2, "corr");
    assertThat(firstChunk.deletedCount()).isEqualTo(2);
    var secondChunk = retentionChunkWriter.deleteTimeBasedChunk(CONVERSATION, justPast, 2, "corr");
    assertThat(secondChunk.deletedCount()).isEqualTo(1);
    assertThat(remainingSeqs(CONVERSATION)).isEmpty();
    assertThat(deletedOutboxCount()).isEqualTo(3);
  }

  private Map<String, Object> snapshotOf(String clientMessageId) {
    return jdbc.queryForObject(
        "SELECT retention_type, retention_ttl_days, retention_max_messages FROM messages"
            + " WHERE client_message_id = ?",
        (rs, rn) -> {
          Map<String, Object> row = new HashMap<>();
          row.put("retention_type", rs.getString("retention_type"));
          row.put("retention_ttl_days", rs.getObject("retention_ttl_days"));
          row.put("retention_max_messages", rs.getObject("retention_max_messages"));
          return row;
        },
        clientMessageId);
  }

  @Test
  void missingTokenIs401() throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder()
            .uri(URI.create("http://localhost:" + port + "/api/v1/messages"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{}"))
            .build();
    HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(response.headers().firstValue("WWW-Authenticate")).contains("Bearer");
    assertThat(header(response.headers().map(), "X-Correlation-ID")).isNotEmpty();
  }

  @Test
  void sendInvalidBodyIs400ValidationFailed() throws Exception {
    List<SendMessageRequest> invalid =
        List.of(
            badClientMessageId(), emptyEnvelopes(), missingKeyMetadata(), oversizedCiphertext());
    for (SendMessageRequest request : invalid) {
      Response response =
          postRaw(mapper.writeValueAsString(request), jwt(USER_11, DEVICE_111), null);
      assertThat(response.status).isEqualTo(400);
      Problem problem = mapper.readValue(response.body, Problem.class);
      assertThat(problem.getCode()).isEqualTo("validation-failed");
      assertThat(problem.getErrors()).isNotEmpty();
    }
    assertThat(messageCount()).isZero();
  }

  @Test
  void retentionBrokerConsumerObservesExactlyOneDeletedEventPerMessage() throws Exception {
    // Insert two expired TIME_BASED messages and one unexpired message.
    insertStoredMessage(
        CONVERSATION, 200L, Instant.now().minus(Duration.ofDays(8)), "TIME_BASED", 7, null, null);
    insertStoredMessage(
        CONVERSATION, 201L, Instant.now().minus(Duration.ofDays(9)), "TIME_BASED", 7, null, null);
    insertStoredMessage(
        CONVERSATION, 202L, Instant.now().minus(Duration.ofDays(1)), "TIME_BASED", 7, null, null);

    // Run retention through the internal trigger the scheduled worker uses.
    Response response = runRetentionInternal(CONVERSATION);
    assertThat(response.status).isEqualTo(200);
    assertThat(parseRun(response).getDeletedCount()).isEqualTo(2);
    assertThat(remainingSeqs(CONVERSATION)).containsExactly(202L);

    // Consume message.deleted.v1 from the real Redpanda topic: exactly one event per deleted
    // message, keyed by the deterministic event ID written at deletion time.
    List<Long> consumedSeqs = consumeDeletedEventsFromBroker(List.of(200L, 201L));
    assertThat(consumedSeqs).containsExactlyInAnyOrder(200L, 201L);
  }

  @Test
  void retentionOverlappingRunsDoNotDoubleDeleteOrDoubleEmit() throws Exception {
    // One expired message that two overlapping runs will both select.
    insertStoredMessage(
        CONVERSATION, 300L, Instant.now().minus(Duration.ofDays(8)), "TIME_BASED", 7, null, null);

    // Two overlapping manual runs race on the same conversation.
    Response first = runRetentionInternal(CONVERSATION);
    Response second = runRetentionInternal(CONVERSATION);
    assertThat(first.status).isEqualTo(200);
    assertThat(second.status).isEqualTo(200);

    // The row is gone and exactly one deletion event was emitted in total.
    assertThat(remainingSeqs(CONVERSATION)).isEmpty();
    assertThat(deletedOutboxCount()).isEqualTo(1);

    // A third run finds nothing and emits nothing more.
    Response third = runRetentionInternal(CONVERSATION);
    assertThat(third.status).isEqualTo(200);
    assertThat(parseRun(third).getDeletedCount()).isZero();
    assertThat(deletedOutboxCount()).isEqualTo(1);
  }

  /**
   * Consumes {@code message.deleted.v1} from the real Redpanda topic and returns the message
   * sequences whose events arrived, waiting up to 30s for the outbox relay to publish them.
   */
  private List<Long> consumeDeletedEventsFromBroker(List<Long> expectedSeqs) throws Exception {
    Properties props = new Properties();
    props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafkaBootstrapServers);
    props.put(ConsumerConfig.GROUP_ID_CONFIG, "retention-it-" + UUID.randomUUID());
    props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
    props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");
    props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
    props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());

    List<Long> observed = new ArrayList<>();
    long deadline = System.currentTimeMillis() + 30_000;
    try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
      consumer.subscribe(List.of("message.deleted.v1"));
      while (System.currentTimeMillis() < deadline
          && !observed.containsAll(expectedSeqs)) {
        for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofSeconds(1))) {
          try {
            JsonNode node = mapper.readTree(record.value());
            JsonNode payload = node.get("payload");
            if (payload != null
                && CONVERSATION.toString().equals(payload.get("conversationId").asText())) {
              observed.add(payload.get("messageSeq").asLong());
            }
          } catch (Exception ignored) {
            // not our event shape
          }
        }
      }
    }
    return observed;
  }

  private SendMessageRequest badClientMessageId() {
    SendMessageRequest request = sendRequest("bad id", "00000000-0000-4000-8000-000000000211");
    return request;
  }

  private SendMessageRequest emptyEnvelopes() {
    SendMessageRequest request = sendRequest("env-empty", "00000000-0000-4000-8000-000000000211");
    request.setEnvelopes(List.of());
    return request;
  }

  private SendMessageRequest missingKeyMetadata() {
    final SendMessageRequest request = sendRequest("no-km", "00000000-0000-4000-8000-000000000211");
    Envelope env = new Envelope();
    env.setRecipientDeviceId(UUID.fromString("00000000-0000-4000-8000-000000000211"));
    env.setCiphertext(Base64.getEncoder().encodeToString("ct".getBytes(StandardCharsets.UTF_8)));
    env.setKeyMetadata(null);
    request.setEnvelopes(List.of(env));
    return request;
  }

  private SendMessageRequest oversizedCiphertext() {
    final SendMessageRequest request =
        sendRequest("oversized", "00000000-0000-4000-8000-000000000211");
    Envelope env = new Envelope();
    env.setRecipientDeviceId(UUID.fromString("00000000-0000-4000-8000-000000000211"));
    env.setCiphertext(Base64.getEncoder().encodeToString(new byte[16385]));
    env.setKeyMetadata(Map.of("scheme", "signal-v1"));
    request.setEnvelopes(List.of(env));
    return request;
  }

  private static List<String> header(Map<String, List<String>> headers, String name) {
    for (Map.Entry<String, List<String>> e : headers.entrySet()) {
      if (e.getKey().equalsIgnoreCase(name)) {
        return e.getValue();
      }
    }
    return List.of();
  }
}
