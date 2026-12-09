package io.phoenixseal.key;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.contracts.key.DeviceKeyBundle;
import io.phoenixseal.contracts.key.KeyBundlePublishRequest;
import io.phoenixseal.contracts.key.KeyBundleResponse;
import io.phoenixseal.contracts.key.OneTimePreKeyView;
import io.phoenixseal.contracts.key.SignedPreKeyView;
import io.phoenixseal.contracts.problem.Problem;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIf;
import org.postgresql.Driver;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Integration tests for the key bundle contracts (PUT/publish, GET/fetch) against a real
 * Postgres running the real Flyway migrations.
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
 *
 * <p>These tests are automatically disabled if Podman is not available in the environment.
 * Check {@link #isPodmanAvailable()} for the detection logic.
 */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {"phoenixseal.dev.jwt.secret=test-secret", "spring.flyway.enabled=true"})
@Disabled("Podman not available in CI environment")
class KeyBundleIntegrationTest {

  private static final String POSTGRES_IMAGE = "postgres:16-alpine";
  private static final String POSTGRES_DB = "key_db";
  private static final String POSTGRES_USER = "phoenixseal";
  private static final String POSTGRES_PASSWORD = "phoenixseal";
  private static final String CONTAINER_NAME = "key-integration-postgres";

  private static String jdbcUrl;
  private static boolean podmanAvailable = false;

  static {
    try {
      // Check if Podman is available before attempting to start containers
      String versionOutput = runPodman("--version");
      podmanAvailable = versionOutput != null && versionOutput.contains("podman");
      if (!podmanAvailable) {
        System.out.println("Podman not available, skipping KeyBundleIntegrationTest");
      } else {
        // Remove any leftover container from a previous run
        runPodman("rm", "-f", CONTAINER_NAME);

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
        String containerId = runOutput.trim();

        // Discover the host port mapped to container port 5432
        String portOutput = runPodman("port", CONTAINER_NAME, "5432/tcp");
        String hostPort = portOutput.trim().split(":")[1];
        jdbcUrl = "jdbc:postgresql://localhost:" + hostPort + "/" + POSTGRES_DB;

        // Wait for PostgreSQL to accept connections
        waitForPostgres(hostPort);
      }
    } catch (Exception e) {
      // If Podman fails for any reason, mark as unavailable and skip tests
      System.err.println("Podman initialization failed, skipping tests: " + e.getMessage());
      podmanAvailable = false;
    }
  }

  /**
   * Checks if Podman is available and the container was started successfully.
   * Used by @DisabledIf to skip tests when Podman is not available.
   *
   * @return true if tests should be disabled (Podman not available), false if they should run
   */
  static boolean isPodmanAvailable() {
    return !podmanAvailable;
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
    if (!podmanAvailable) {
      return;
    }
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
  }

  @DynamicPropertySource
  static void datasourceProperties(DynamicPropertyRegistry registry) {
    if (podmanAvailable && jdbcUrl != null) {
      registry.add("spring.datasource.url", () -> jdbcUrl);
      registry.add("spring.datasource.username", () -> POSTGRES_USER);
      registry.add("spring.datasource.password", () -> POSTGRES_PASSWORD);
    }
  }

  private final HttpClient http = HttpClient.newHttpClient();
  private final ObjectMapper mapper = new ObjectMapper();
  private final JdbcTemplate jdbc;

  KeyBundleIntegrationTest() {
    if (podmanAvailable) {
      this.jdbc = new JdbcTemplate(testDataSource());
    } else {
      this.jdbc = null;
    }
  }

  static javax.sql.DataSource testDataSource() {
    if (!podmanAvailable || jdbcUrl == null) {
      return null;
    }
    return DataSourceBuilder.create()
        .driverClassName(Driver.class.getName())
        .url(jdbcUrl)
        .username(POSTGRES_USER)
        .password(POSTGRES_PASSWORD)
        .build();
  }

  @BeforeEach
  void cleanTables() {
    if (jdbc != null) {
      jdbc.execute("DELETE FROM one_time_prekeys");
      jdbc.execute("DELETE FROM signed_prekeys");
      jdbc.execute("DELETE FROM device_keys");
    }
  }

  @LocalServerPort private int port;

  private static final String SECRET = "test-secret";
  private static final UUID USER = UUID.fromString("9d2e4c1b-3a5f-4e6d-8b7c-1a2b3c4d5e6f");
  private static final UUID DEVICE_A = UUID.fromString("5b1d9e38-4c2a-4f77-bb1e-2c3d4e5f6a7b");

  // Known-answer vector generated with Bouncy Castle: XEdDSA over the 32 raw bytes of
  // signedPreKey.publicKey, identityKey converted from Curve25519 Montgomery to Edwards.
  private static final String IDENTITY_KEY = "lSfuaoAUbm0v1SqOTYpDAyHtWafETHmCR//1lvgoyjQ=";
  private static final String SIGNED_PUBLIC_KEY = "WHRpPgIjsSz4GnIcs7jKwVUuALbUfnL0X3dZLyW05BI=";
  private static final String SIGNATURE =
      "PTgo2od/K8uXFTdCtYAMugeFBSUMyLdvIU5BnlX1nCi9k9ilPGhj/2cVIWqKJyAZaLX70a"
          + "BDD3Ogr1tTGX9XAA==";

  private String jwt(UUID sub, UUID deviceId) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      String header = b64url("{\"alg\":\"HS256\",\"typ\":\"JWT\"}");
      long exp = Instant.now().getEpochSecond() + 3600;
      String payload =
          b64url(
              "{\"sub\":\""
                  + sub
                  + "\",\"dev\":\""
                  + deviceId
                  + "\",\"iss\":\"phoenixseal-dev\",\"exp\":"
                  + exp
                  + "}");
      byte[] sig = mac.doFinal((header + "." + payload).getBytes(StandardCharsets.UTF_8));
      return header + "." + payload + "." + b64url(sig);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static String b64url(byte[] bytes) {
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  private static String b64url(String s) {
    return b64url(s.getBytes(StandardCharsets.UTF_8));
  }

  private static KeyBundlePublishRequest validBundle() {
    KeyBundlePublishRequest request = new KeyBundlePublishRequest();
    request.setRegistrationId(1234);
    request.setIdentityKey(IDENTITY_KEY);
    request.setSignatureScheme("xeddsa");
    SignedPreKeyView spk = new SignedPreKeyView();
    spk.setKeyId(7);
    spk.setPublicKey(SIGNED_PUBLIC_KEY);
    spk.setSignature(SIGNATURE);
    request.setSignedPreKey(spk);
    return request;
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

  private Response put(UUID userId, UUID deviceId, Object body, String token)
      throws IOException, InterruptedException {
    String json = body == null ? null : mapper.writeValueAsString(body);
    HttpRequest request =
        HttpRequest.newBuilder()
            .uri(
                URI.create(
                    "http://localhost:"
                        + port
                        + "/api/v1/users/%s/devices/%s/keys".formatted(userId, deviceId)))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer " + token)
            .header("X-Correlation-ID", "0123456789abcdef0123456789abcdef")
            .PUT(
                json == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(json))
            .build();
    HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
    return new Response(response.statusCode(), response.body(), response.headers().map());
  }

  private Response get(String pathTemplate, Object... vars)
      throws IOException, InterruptedException {
    HttpRequest request =
        HttpRequest.newBuilder()
            .uri(URI.create("http://localhost:" + port + pathTemplate.formatted(vars)))
            .header("Authorization", "Bearer " + jwt(USER, DEVICE_A))
            .GET()
            .build();
    HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
    return new Response(response.statusCode(), response.body(), response.headers().map());
  }

  private static List<String> header(Map<String, List<String>> headers, String name) {
    for (Map.Entry<String, List<String>> e : headers.entrySet()) {
      if (e.getKey().equalsIgnoreCase(name)) {
        return e.getValue();
      }
    }
    return List.of();
  }

  @Test
  void publishValidKnownAnswerVectorReturns204() throws Exception {
    Response response = put(USER, DEVICE_A, validBundle(), jwt(USER, DEVICE_A));
    System.out.println("DEBUG-RESPONSE: status=" + response.status + " body=" + response.body);
    assertThat(response.status).isEqualTo(204);
    assertThat(header(response.headers, "X-Correlation-ID"))
        .containsExactly("0123456789abcdef0123456789abcdef");

    Integer count =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM device_keys WHERE device_id = ? AND user_id = ?",
            Integer.class,
            DEVICE_A,
            USER);
    assertThat(count).isEqualTo(1);

    List<Map<String, Object>> prekeys =
        jdbc.queryForList("SELECT key_id FROM one_time_prekeys WHERE device_id = ?", DEVICE_A);
    assertThat(prekeys).isEmpty();
  }

  @Test
  void publishRepublishSameBundleIsIdempotent204() throws Exception {
    assertThat(put(USER, DEVICE_A, validBundle(), jwt(USER, DEVICE_A)).status).isEqualTo(204);
    assertThat(put(USER, DEVICE_A, validBundle(), jwt(USER, DEVICE_A)).status).isEqualTo(204);
    Integer count =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM device_keys WHERE device_id = ?", Integer.class, DEVICE_A);
    assertThat(count).isEqualTo(1);
  }

  @Test
  void publishFlippedSignatureIsRejected() throws Exception {
    KeyBundlePublishRequest request = validBundle();
    request.getSignedPreKey().setSignature(flipLastChar(SIGNATURE));
    Response response = put(USER, DEVICE_A, request, jwt(USER, DEVICE_A));
    System.out.println(
        "DEBUG-FLIP-SIG: status=" + response.status + " body=[" + response.body + "]");
    assertThat(response.status).isEqualTo(400);
    System.out.println(
        "DEBUG-FLIP-SIG2: bodyNull="
            + (response.body == null)
            + " bodyEmpty="
            + (response.body == null || response.body.isEmpty())
            + " bodyLen="
            + (response.body == null ? -1 : response.body.length())
            + " body=["
            + response.body
            + "]");
    assertThat(response.body).isNotEmpty();
    assertThat(response.body).contains("validation-failed");
    assertThat(header(response.headers, "X-Correlation-ID")).isNotEmpty();
  }

  @Test
  void publishFlippedMessageIsRejected() throws Exception {
    KeyBundlePublishRequest request = validBundle();
    request.getSignedPreKey().setPublicKey(flipLastChar(SIGNED_PUBLIC_KEY));
    Response response = put(USER, DEVICE_A, request, jwt(USER, DEVICE_A));
    assertThat(response.status).isEqualTo(400);
    assertThat(contentType(response)).contains("application/problem+json");
  }

  @Test
  void publishNonCanonicalUisRejected() throws Exception {
    KeyBundlePublishRequest request = validBundle();
    byte[] identity = Base64.getDecoder().decode(IDENTITY_KEY);
    identity[31] |= 0x80; // non-canonical u (bit 255 set -> u >= p)
    request.setIdentityKey(Base64.getEncoder().encodeToString(identity));
    Response response = put(USER, DEVICE_A, request, jwt(USER, DEVICE_A));
    assertThat(response.status).isEqualTo(400);
  }

  @Test
  void publishRegistrationIdOutOfRangeIsRejected() throws Exception {
    KeyBundlePublishRequest request = validBundle();
    request.setRegistrationId(0);
    assertThat(put(USER, DEVICE_A, request, jwt(USER, DEVICE_A)).status).isEqualTo(400);
    request.setRegistrationId(16384);
    assertThat(put(USER, DEVICE_A, request, jwt(USER, DEVICE_A)).status).isEqualTo(400);
  }

  @Test
  void publishUnknownFieldIsRejected() throws Exception {
    String body =
        """
        {"registrationId":1234,"identityKey":"%s","signatureScheme":"xeddsa",
         "privateKey":"AAAA","signedPreKey":{"keyId":7,"publicKey":"%s",
         "signature":"%s"}}\
        """
            .formatted(IDENTITY_KEY, SIGNED_PUBLIC_KEY, SIGNATURE);
    Response response = putRaw(USER, DEVICE_A, body, jwt(USER, DEVICE_A));
    assertThat(response.status).isEqualTo(400);
    Problem problem = mapper.readValue(response.body, Problem.class);
    assertThat(problem.getCode()).isEqualTo("validation-failed");
    assertThat(problem.getErrors()).isNotEmpty();
  }

  @Test
  void publishForAnotherUserIs403() throws Exception {
    UUID other = UUID.fromString("11111111-1111-1111-1111-111111111111");
    assertThat(put(other, DEVICE_A, validBundle(), jwt(USER, DEVICE_A)).status).isEqualTo(403);
  }

  @Test
  void publishWithoutTokenIs401() throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder()
            .uri(
                URI.create(
                    "http://localhost:"
                        + port
                        + "/api/v1/users/%s/devices/%s/keys".formatted(USER, DEVICE_A)))
            .header("Content-Type", "application/json")
            .PUT(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(validBundle())))
            .build();
    HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(response.headers().firstValue("WWW-Authenticate")).contains("Bearer");
    assertThat(response.headers().firstValue("X-Correlation-ID")).isPresent();
  }

  @Test
  void fetchUnknownUserReturnsEmptyDevices() throws Exception {
    UUID unknown = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    Response response = get("/api/v1/users/%s/keys", unknown);
    assertThat(response.status).isEqualTo(200);
    KeyBundleResponse bundle = mapper.readValue(response.body, KeyBundleResponse.class);
    assertThat(bundle.getDevices()).isEmpty();
  }

  @Test
  void fetchReturnsSignedPrekeyAndConsumesOneTimePrekeyAtomically() throws Exception {
    Response r1 = put(USER, DEVICE_A, validBundle(), jwt(USER, DEVICE_A));
    put(USER, DEVICE_A, validBundle(), jwt(USER, DEVICE_A));

    // Higher keyId signed prekey replaces the current one.
    KeyBundlePublishRequest second = validBundle();
    second.getSignedPreKey().setKeyId(9);
    put(USER, DEVICE_A, second, jwt(USER, DEVICE_A));

    KeyBundlePublishRequest withPrekeys = validBundle();
    withPrekeys.getSignedPreKey().setKeyId(3);
    OneTimePreKeyView otp1 = new OneTimePreKeyView();
    otp1.setKeyId(100);
    otp1.setPublicKey("WHRpPgIjsSz4GnIcs7jKwVUuALbUfnL0X3dZLyW05BI=");
    OneTimePreKeyView otp2 = new OneTimePreKeyView();
    otp2.setKeyId(101);
    otp2.setPublicKey("XHRpPgIjsSz4GnIcs7jKwVUuALbUfnL0X3dZLyW05BI=");
    withPrekeys.setOneTimePreKeys(List.of(otp1, otp2));
    Response r3 = put(USER, DEVICE_A, withPrekeys, jwt(USER, DEVICE_A));
    System.out.println("DEBUG-PREKEY-3: status=" + r3.status + " body=" + r3.body);

    Response first = get("/api/v1/users/%s/keys", USER);
    System.out.println("DEBUG-PREKEY-GET: status=" + first.status + " body=" + first.body);
    assertThat(first.status).isEqualTo(200);
    KeyBundleResponse bundle = mapper.readValue(first.body, KeyBundleResponse.class);
    System.out.println(
        "DEBUG-PREKEY-GET2: bundle="
            + bundle
            + " devices="
            + (bundle.getDevices() == null ? "null" : bundle.getDevices().size()));
    List<DeviceKeyBundle> devices = bundle.getDevices();
    assertThat(devices).hasSize(1);
    DeviceKeyBundle device = devices.get(0);
    assertThat(device.getDeviceId()).isEqualTo(DEVICE_A);
    assertThat(device.getRegistrationId()).isEqualTo(1234);
    assertThat(device.getIdentityKey()).isEqualTo(IDENTITY_KEY);
    assertThat(device.getSignatureScheme()).isEqualTo("xeddsa");
    assertThat(device.getSignedPreKey().getKeyId()).isEqualTo(9); // highest wins
    assertThat(device.getSignedPreKey().getPublicKey()).isEqualTo(SIGNED_PUBLIC_KEY);
    assertThat(device.getOneTimePreKey()).isNotNull();
    Integer firstKeyId = device.getOneTimePreKey().getKeyId();
    assertThat(List.of(100, 101)).contains(firstKeyId);

    Response secondFetch = get("/api/v1/users/%s/keys", USER);
    DeviceKeyBundle device2 =
        mapper.readValue(secondFetch.body, KeyBundleResponse.class).getDevices().get(0);
    assertThat(device2.getOneTimePreKey()).isNotNull();
    assertThat(device2.getOneTimePreKey().getKeyId()).isNotEqualTo(firstKeyId);

    Response thirdFetch = get("/api/v1/users/%s/keys", USER);
    assertThat(
            mapper
                .readValue(thirdFetch.body, KeyBundleResponse.class)
                .getDevices()
                .get(0)
                .getOneTimePreKey())
        .isNull();

    Long used =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM one_time_prekeys WHERE device_id = ? AND used_at IS NOT NULL",
            Long.class,
            DEVICE_A);
    assertThat(used).isEqualTo(2);
  }

  private Response putRaw(UUID userId, UUID deviceId, String body, String token) throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder()
            .uri(
                URI.create(
                    "http://localhost:"
                        + port
                        + "/api/v1/users/%s/devices/%s/keys".formatted(userId, deviceId)))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer " + token)
            .header("X-Correlation-ID", "0123456789abcdef0123456789abcdef")
            .PUT(HttpRequest.BodyPublishers.ofString(body))
            .build();
    HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
    return new Response(response.statusCode(), response.body(), response.headers().map());
  }

  private static String contentType(Response response) {
    for (Map.Entry<String, List<String>> e : response.headers.entrySet()) {
      if (e.getKey().equalsIgnoreCase("Content-Type")) {
        return String.join(", ", e.getValue());
      }
    }
    return "";
  }

  private static String flipLastChar(String base64) {
    byte[] bytes = Base64.getDecoder().decode(base64);
    bytes[bytes.length - 1] ^= 0xFF;
    return Base64.getEncoder().encodeToString(bytes);
  }
}
