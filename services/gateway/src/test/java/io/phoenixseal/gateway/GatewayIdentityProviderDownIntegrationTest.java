package io.phoenixseal.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import io.phoenixseal.contracts.problem.Problem;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Verifies that an unreachable identity provider is reported as {@code 503 IDENTITY_PROVIDER_DOWN}
 * rather than as an authentication failure. The JWKS endpoint points at a closed port, so the
 * decoder fails while fetching the signing keys.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "phoenixseal.keycloak.jwks-uri=" + GatewayIdentityProviderDownIntegrationTest.JWKS_URI,
      "phoenixseal.keycloak.issuer-uri=" + GatewayIdentityProviderDownIntegrationTest.ISSUER_URI
    })
class GatewayIdentityProviderDownIntegrationTest {

  static final String ISSUER_URI = "http://127.0.0.1:1/realms/phoenixseal";
  static final String JWKS_URI = ISSUER_URI + "/protocol/openid-connect/certs";

  private static final String UNSIGNED_TOKEN = header() + "." + payload() + ".c2ln";

  @LocalServerPort
  private int gatewayPort;

  @Test
  void unreachableIdentityProviderReturns503IdentityProviderDown() {
    WebTestClient client = WebTestClient.bindToServer()
        .baseUrl("http://localhost:" + gatewayPort)
        .responseTimeout(Duration.ofSeconds(30))
        .build();

    Problem problem = client.get()
        .uri("/api/v1/me")
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + UNSIGNED_TOKEN)
        .exchange()
        .expectStatus().isEqualTo(503)
        .expectHeader().contentType(MediaType.parseMediaType("application/problem+json"))
        .expectBody(Problem.class)
        .returnResult()
        .getResponseBody();

    assertThat(problem).isNotNull();
    assertThat(problem.getCode()).isEqualTo("IDENTITY_PROVIDER_DOWN");
    assertThat(problem.getStatus()).isEqualTo(503);
  }

  private static String header() {
    return Base64.getUrlEncoder().withoutPadding()
        .encodeToString("{\"alg\":\"RS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
  }

  private static String payload() {
    String claims = "{\"sub\":\"alice\",\"exp\":9999999999,\"iss\":\"" + ISSUER_URI + "\"}";
    return Base64.getUrlEncoder().withoutPadding()
        .encodeToString(claims.getBytes(StandardCharsets.UTF_8));
  }
}
