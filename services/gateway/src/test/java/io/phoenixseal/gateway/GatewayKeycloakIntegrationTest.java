package io.phoenixseal.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.phoenixseal.contracts.problem.Problem;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * End-to-end tests for the gateway against a real Keycloak instance and a stub downstream
 * service. They prove that tokens are validated, the identity reaches downstream services as a
 * trusted header, and that every authentication failure maps to the documented problem code.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers(disabledWithoutDocker = true)
class GatewayKeycloakIntegrationTest {

  private static final String REALM = "phoenixseal";
  private static final String CLIENT_ID = "phoenixseal-gateway";
  private static final String CLIENT_SECRET = "gateway-secret-change-in-production";
  private static final String EXPIRY_CLIENT_ID = "expiry-test";
  private static final String TEST_USER = "alice";
  private static final String TEST_PASSWORD = "password";
  private static final String USER_ID_HEADER = "X-User-Id";
  private static final String DEVICE_ID_HEADER = "X-Device-Id";
  private static final String PROBLEM_JSON = "application/problem+json";

  private static final StubDownstream DOWNSTREAM = StubDownstream.start();

  @Container
  static GenericContainer<?> keycloak = new GenericContainer<>(
      DockerImageName.parse("quay.io/keycloak/keycloak:24.0.2"))
      .withCommand("start-dev", "--http-port=8080", "--import-realm")
      .withEnv("KEYCLOAK_ADMIN", "admin")
      .withEnv("KEYCLOAK_ADMIN_PASSWORD", "admin")
      .withEnv("KC_DB", "dev-file")
      .withEnv("KC_HEALTH_ENABLED", "true")
      .withCopyFileToContainer(
          MountableFile.forClasspathResource("keycloak/realm-export.json"),
          "/opt/keycloak/data/import/realm-export.json")
      .withExposedPorts(8080)
      .waitingFor(Wait.forHttp("/health/ready").forStatusCode(200))
      .withStartupTimeout(Duration.ofMinutes(3));

  @LocalServerPort
  private int gatewayPort;

  private final ObjectMapper objectMapper = new ObjectMapper();

  private WebTestClient webTestClient;

  @DynamicPropertySource
  static void configureProperties(DynamicPropertyRegistry registry) {
    registry.add("phoenixseal.keycloak.jwks-uri", () -> keycloakUrl()
        + "/realms/" + REALM + "/protocol/openid-connect/certs");
    registry.add("phoenixseal.keycloak.issuer-uri", () -> keycloakUrl() + "/realms/" + REALM);
    registry.add("phoenixseal.keycloak.clock-skew-seconds", () -> "0");
    registry.add("phoenixseal.routes.user-service-uri",
        () -> "http://127.0.0.1:" + DOWNSTREAM.port());
    registry.add("phoenixseal.routes.message-service-uri",
        () -> "http://127.0.0.1:" + DOWNSTREAM.port());
  }

  @BeforeEach
  void createClient() {
    webTestClient = WebTestClient.bindToServer()
        .baseUrl("http://localhost:" + gatewayPort)
        .responseTimeout(Duration.ofSeconds(30))
        .build();
  }

  @AfterAll
  static void stopDownstream() {
    DOWNSTREAM.close();
  }

  @Test
  void validTokenReachesDownstreamWithVerifiedUserIdHeader() throws Exception {
    String token = userToken();

    webTestClient.get()
        .uri("/api/v1/me")
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
        .exchange()
        .expectStatus().isOk();

    StubDownstream.Received received = DOWNSTREAM.awaitRequest();
    assertThat(received.path()).isEqualTo("/api/v1/me");
    assertThat(received.userIds()).containsExactly(subjectOf(token));
  }

  @Test
  void spoofedUserIdHeaderIsReplacedByValidatedIdentity() throws Exception {
    String token = userToken();

    webTestClient.get()
        .uri("/api/v1/me")
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
        .header(USER_ID_HEADER, "attacker")
        .exchange()
        .expectStatus().isOk();

    StubDownstream.Received received = DOWNSTREAM.awaitRequest();
    assertThat(received.userIds()).containsExactly(subjectOf(token));
    assertThat(received.deviceIds()).containsExactly(deviceOf(token));
  }

  @Test
  void receiptsRouteReachesMessageServiceWithVerifiedDeviceIdHeader() throws Exception {
    String token = userToken();

    webTestClient.post()
        .uri("/api/v1/receipts")
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue("{}")
        .exchange()
        .expectStatus().isOk();

    StubDownstream.Received received = DOWNSTREAM.awaitRequest();
    assertThat(received.path()).isEqualTo("/api/v1/receipts");
    assertThat(received.userIds()).containsExactly(subjectOf(token));
    assertThat(received.deviceIds()).containsExactly(deviceOf(token));
  }

  @Test
  void spoofedDeviceIdHeaderIsReplacedByVerifiedClaim() throws Exception {
    String token = userToken();

    webTestClient.post()
        .uri("/api/v1/receipts")
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
        .header(DEVICE_ID_HEADER, "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa")
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue("{}")
        .exchange()
        .expectStatus().isOk();

    StubDownstream.Received received = DOWNSTREAM.awaitRequest();
    assertThat(received.deviceIds()).containsExactly(deviceOf(token));
  }

  @Test
  void tokenWithoutDeviceClaimReturns401InvalidToken() throws Exception {
    String token = noDeviceToken();

    Problem problem = webTestClient.post()
        .uri("/api/v1/receipts")
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue("{}")
        .exchange()
        .expectStatus().isUnauthorized()
        .expectHeader().contentType(MediaType.parseMediaType(PROBLEM_JSON))
        .expectBody(Problem.class)
        .returnResult()
        .getResponseBody();

    assertThat(problem).isNotNull();
    assertThat(problem.getCode()).isEqualTo("INVALID_TOKEN");
    assertThat(problem.getStatus()).isEqualTo(401);
  }

  @Test
  void expiredTokenReturns401TokenExpiredWithRetryAfter() throws Exception {
    String token = shortLivedToken();
    waitUntilExpired(token);

    Problem problem = webTestClient.get()
        .uri("/api/v1/me")
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
        .exchange()
        .expectStatus().isUnauthorized()
        .expectHeader().valueEquals(HttpHeaders.RETRY_AFTER, "60")
        .expectHeader().contentType(MediaType.parseMediaType(PROBLEM_JSON))
        .expectBody(Problem.class)
        .returnResult()
        .getResponseBody();

    assertThat(problem).isNotNull();
    assertThat(problem.getCode()).isEqualTo("TOKEN_EXPIRED");
    assertThat(problem.getStatus()).isEqualTo(401);
  }

  @Test
  void invalidTokenReturns401InvalidToken() {
    String invalidToken = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9"
        + ".eyJzdWIiOiIxMjM0NTY3ODkwIiwibmFtZSI6IkpvaG4gRG9lIiwiaWF0IjoxNTE2MjM5MDIyfQ"
        + ".SflKxwRJSMeKKF2QT4fwpMeJf36POk6yJV_adQssw5c";

    Problem problem = webTestClient.get()
        .uri("/api/v1/me")
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + invalidToken)
        .exchange()
        .expectStatus().isUnauthorized()
        .expectHeader().contentType(MediaType.parseMediaType(PROBLEM_JSON))
        .expectBody(Problem.class)
        .returnResult()
        .getResponseBody();

    assertThat(problem).isNotNull();
    assertThat(problem.getCode()).isEqualTo("INVALID_TOKEN");
    assertThat(problem.getStatus()).isEqualTo(401);
  }

  @Test
  void missingTokenReturns401Unauthenticated() {
    Problem problem = webTestClient.get()
        .uri("/api/v1/me")
        .exchange()
        .expectStatus().isUnauthorized()
        .expectHeader().contentType(MediaType.parseMediaType(PROBLEM_JSON))
        .expectBody(Problem.class)
        .returnResult()
        .getResponseBody();

    assertThat(problem).isNotNull();
    assertThat(problem.getCode()).isEqualTo("UNAUTHENTICATED");
    assertThat(problem.getStatus()).isEqualTo(401);
  }

  @Test
  void tokenIssuedForAnotherIssuerReturns401InvalidToken() throws Exception {
    String foreignHostToken = foreignIssuerToken();
    assertThat(issuerOf(foreignHostToken)).isNotEqualTo(keycloakUrl() + "/realms/" + REALM);

    Problem problem = webTestClient.get()
        .uri("/api/v1/me")
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + foreignHostToken)
        .exchange()
        .expectStatus().isUnauthorized()
        .expectHeader().contentType(MediaType.parseMediaType(PROBLEM_JSON))
        .expectBody(Problem.class)
        .returnResult()
        .getResponseBody();

    assertThat(problem).isNotNull();
    assertThat(problem.getCode()).isEqualTo("INVALID_TOKEN");
  }

  @Test
  void publicEndpointsAccessibleWithoutToken() {
    webTestClient.get()
        .uri("/actuator/health")
        .exchange()
        .expectStatus().isOk();

    webTestClient.get()
        .uri("/actuator/health/readiness")
        .exchange()
        .expectStatus().isOk();

    webTestClient.get()
        .uri("/api-docs")
        .exchange()
        .expectStatus().value(status -> assertThat(status).isNotIn(401, 403));
  }

  @Test
  void serviceTokenReachesDownstreamWithServicePrefixedIdentity() throws Exception {
    String serviceToken = clientCredentialsToken();

    webTestClient.get()
        .uri("/api/v1/me")
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceToken)
        .exchange()
        .expectStatus().isOk();

    StubDownstream.Received received = DOWNSTREAM.awaitRequest();
    assertThat(received.userIds()).containsExactly("service:" + subjectOf(serviceToken));
  }

  private String userToken() {
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    form.add("grant_type", "password");
    form.add("username", TEST_USER);
    form.add("password", TEST_PASSWORD);
    form.add("client_id", CLIENT_ID);
    form.add("client_secret", CLIENT_SECRET);
    return requestAccessToken(keycloakUrl(), form);
  }

  private String clientCredentialsToken() {
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    form.add("grant_type", "client_credentials");
    form.add("client_id", "user-service");
    form.add("client_secret", "user-service-secret-change-in-production");
    return requestAccessToken(keycloakUrl(), form);
  }

  private String noDeviceToken() {
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    form.add("grant_type", "password");
    form.add("username", TEST_USER);
    form.add("password", TEST_PASSWORD);
    form.add("client_id", "no-device-test");
    return requestAccessToken(keycloakUrl(), form);
  }

  private String shortLivedToken() {
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    form.add("grant_type", "password");
    form.add("username", TEST_USER);
    form.add("password", TEST_PASSWORD);
    form.add("client_id", EXPIRY_CLIENT_ID);
    return requestAccessToken(keycloakUrl(), form);
  }

  private String foreignIssuerToken() {
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    form.add("grant_type", "password");
    form.add("username", TEST_USER);
    form.add("password", TEST_PASSWORD);
    form.add("client_id", CLIENT_ID);
    form.add("client_secret", CLIENT_SECRET);
    // Keycloak derives iss from the request host, so this token is genuinely signed but
    // its issuer is not the one the gateway was configured with.
    return requestAccessToken("http://127.0.0.1:" + keycloak.getMappedPort(8080), form);
  }

  private String requestAccessToken(String baseUrl, MultiValueMap<String, String> form) {
    String response = WebClient.create()
        .post()
        .uri(baseUrl + "/realms/" + REALM + "/protocol/openid-connect/token")
        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
        .body(BodyInserters.fromFormData(form))
        .retrieve()
        .bodyToMono(String.class)
        .block(Duration.ofSeconds(30));

    try {
      return objectMapper.readTree(response).get("access_token").asText();
    } catch (IOException e) {
      throw new IllegalStateException("Token endpoint returned an unreadable response", e);
    }
  }

  private void waitUntilExpired(String token) throws Exception {
    long expiresAt = claimsOf(token).get("exp").asLong();
    long waitMillis = (expiresAt * 1000L) - System.currentTimeMillis() + 1000L;
    if (waitMillis > 0) {
      Thread.sleep(waitMillis);
    }
  }

  private String subjectOf(String token) throws IOException {
    return claimsOf(token).get("sub").asText();
  }

  private String deviceOf(String token) throws IOException {
    return claimsOf(token).get("dev").asText();
  }

  private String issuerOf(String token) throws IOException {
    return claimsOf(token).get("iss").asText();
  }

  private JsonNode claimsOf(String token) throws IOException {
    String payload = new String(
        Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8);
    return objectMapper.readTree(payload);
  }

  private static String keycloakUrl() {
    return "http://" + keycloak.getHost() + ":" + keycloak.getMappedPort(8080);
  }

  /** Minimal HTTP server standing in for a downstream service so headers can be asserted. */
  private static final class StubDownstream implements AutoCloseable {

    private record Received(String path, List<String> userIds, List<String> deviceIds) {
    }

    private final HttpServer server;
    private final AtomicReference<Received> lastRequest = new AtomicReference<>();

    private StubDownstream(HttpServer server) {
      this.server = server;
    }

    static StubDownstream start() {
      try {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        StubDownstream downstream = new StubDownstream(server);
        server.createContext("/", exchange -> {
          HttpHeaders headers = new HttpHeaders();
          headers.putAll(exchange.getRequestHeaders());
          downstream.lastRequest.set(new Received(
              exchange.getRequestURI().getPath(),
              headers.get(USER_ID_HEADER),
              headers.get(DEVICE_ID_HEADER)));
          byte[] body = "{\"stub\":true}".getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().set(HttpHeaders.CONTENT_TYPE, "application/json");
          exchange.sendResponseHeaders(HttpStatus.OK.value(), body.length);
          try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
          }
        });
        server.start();
        return downstream;
      } catch (IOException e) {
        throw new IllegalStateException("Could not start the stub downstream service", e);
      }
    }

    int port() {
      return server.getAddress().getPort();
    }

    Received awaitRequest() {
      long deadline = System.currentTimeMillis() + Duration.ofSeconds(10).toMillis();
      Received received = lastRequest.get();
      while (received == null && System.currentTimeMillis() < deadline) {
        try {
          Thread.sleep(50L);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          break;
        }
        received = lastRequest.get();
      }
      if (received == null) {
        throw new AssertionError("The downstream service received no request");
      }
      lastRequest.set(null);
      return received;
    }

    @Override
    public void close() {
      server.stop(0);
    }
  }
}
