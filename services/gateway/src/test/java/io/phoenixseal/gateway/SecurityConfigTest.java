package io.phoenixseal.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import io.phoenixseal.contracts.problem.Problem;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Tests for the Spring Security OAuth2 Resource Server configuration.
 * Tests the filter chain configuration and error handling.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SecurityConfigTest {

  @Autowired
  private WebTestClient webTestClient;

  @Test
  void actuatorEndpointsArePublic() {
    webTestClient.get().uri("/actuator/health")
        .exchange()
        .expectStatus().isOk()
        .expectBody()
        .jsonPath("$.status").isEqualTo("UP");
  }

  @Test
  void apiDocsEndpointsArePublic() {
    webTestClient.get().uri("/api-docs")
        .exchange()
        .expectStatus().isOk();
  }

  @Test
  void protectedRouteWithoutTokenReturns401() {
    webTestClient.get().uri("/api/v1/test")
        .exchange()
        .expectStatus().isUnauthorized()
        .expectHeader().contentType(MediaType.parseMediaType("application/problem+json"))
        .expectBody(Problem.class)
        .value(problem -> {
          assertThat(problem.getCode()).isEqualTo("UNAUTHENTICATED");
          assertThat(problem.getStatus()).isEqualTo(401);
        });
  }

  @Test
  void protectedRouteWithInvalidTokenReturns401() {
    webTestClient.get().uri("/api/v1/test")
        .header("Authorization", "Bearer invalid.token.here")
        .exchange()
        .expectStatus().isUnauthorized()
        .expectHeader().contentType(MediaType.parseMediaType("application/problem+json"))
        .expectBody(Problem.class)
        .value(problem -> {
          assertThat(problem.getCode()).isEqualTo("INVALID_TOKEN");
          assertThat(problem.getStatus()).isEqualTo(401);
        });
  }

  @Test
  void protectedRouteWithMalformedTokenReturns401() {
    webTestClient.get().uri("/api/v1/test")
        .header("Authorization", "Bearer not.a.jwt")
        .exchange()
        .expectStatus().isUnauthorized()
        .expectBody(Problem.class)
        .value(problem -> {
          assertThat(problem.getCode()).isEqualTo("INVALID_TOKEN");
        });
  }

  @Test
  void healthEndpointIsPublic() {
    webTestClient.get().uri("/health")
        .exchange()
        .expectStatus().isOk();
  }
}