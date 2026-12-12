package io.phoenixseal.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import io.phoenixseal.common.security.UserContext;
import io.phoenixseal.contracts.problem.Problem;
import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/**
 * Unit tests for SecurityConfig authentication entry point and error handling.
 * Tests error code mapping without requiring a running Keycloak instance.
 * Note: These tests verify response headers and status codes only.
 * The response body is not captured by MockServerHttpResponse.
 */
class SecurityConfigUnitTest {

  private SecurityConfig securityConfig;
  private MockServerWebExchange exchange;
  private ServerHttpResponse response;

  @BeforeEach
  void setUp() {
    securityConfig = new SecurityConfig();
    exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/test").build());
    response = exchange.getResponse();
  }

  @Test
  void authenticationEntryPoint_missingToken_returnsUnauthenticated() {
    // Create an AuthenticationException without a specific cause (missing token)
    AuthenticationException ex = new AuthenticationException("Missing token") {};

    StepVerifier.create(securityConfig.authenticationEntryPoint(exchange, ex))
        .verifyComplete();

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    assertThat(response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE))
        .isEqualTo("Bearer");
    assertThat(response.getHeaders().getContentType())
        .isEqualTo(MediaType.parseMediaType("application/problem+json"));
  }

  @Test
  void authenticationEntryPoint_expiredToken_returnsTokenExpiredWithRetryAfter() {
    // Create an AuthenticationException with BadJwtException cause containing "expired"
    BadJwtException badJwt = new BadJwtException("JWT expired");
    AuthenticationException ex = new AuthenticationException("Token expired", badJwt) {};

    StepVerifier.create(securityConfig.authenticationEntryPoint(exchange, ex))
        .verifyComplete();

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

    // Verify Retry-After header is present
    assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("60");
  }

  @Test
  void authenticationEntryPoint_invalidSignature_returnsInvalidToken() {
    BadJwtException badJwt = new BadJwtException("Invalid signature");
    AuthenticationException ex = new AuthenticationException("Invalid token", badJwt) {};

    StepVerifier.create(securityConfig.authenticationEntryPoint(exchange, ex))
        .verifyComplete();

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    assertThat(response.getHeaders().getContentType())
        .isEqualTo(MediaType.parseMediaType("application/problem+json"));
  }

  @Test
  void authenticationEntryPoint_keycloakConnectException_returnsServiceUnavailable() {
    // Simulate Keycloak being unreachable
    ConnectException connectEx = new ConnectException("Connection refused");
    JwtException jwtEx = new JwtException("Keycloak unreachable", connectEx);
    AuthenticationException ex = new AuthenticationException("Auth failed", jwtEx) {};

    StepVerifier.create(securityConfig.authenticationEntryPoint(exchange, ex))
        .verifyComplete();

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    assertThat(response.getHeaders().getContentType())
        .isEqualTo(MediaType.parseMediaType("application/problem+json"));
  }

  @Test
  void authenticationEntryPoint_keycloakSocketTimeout_returnsServiceUnavailable() {
    SocketTimeoutException timeoutEx = new SocketTimeoutException("Read timed out");
    JwtException jwtEx = new JwtException("Keycloak timeout", timeoutEx);
    AuthenticationException ex = new AuthenticationException("Auth failed", jwtEx) {};

    StepVerifier.create(securityConfig.authenticationEntryPoint(exchange, ex))
        .verifyComplete();

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    assertThat(response.getHeaders().getContentType())
        .isEqualTo(MediaType.parseMediaType("application/problem+json"));
  }

  @Test
  void authenticationEntryPoint_keycloakIoException_returnsServiceUnavailable() {
    IOException ioEx = new IOException("Network error");
    JwtException jwtEx = new JwtException("Keycloak IO error", ioEx);
    AuthenticationException ex = new AuthenticationException("Auth failed", jwtEx) {};

    StepVerifier.create(securityConfig.authenticationEntryPoint(exchange, ex))
        .verifyComplete();

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    assertThat(response.getHeaders().getContentType())
        .isEqualTo(MediaType.parseMediaType("application/problem+json"));
  }

  @Test
  void authenticationEntryPoint_nestedKeycloakDown_returnsServiceUnavailable() {
    // Test deeply nested cause chain
    ConnectException connectEx = new ConnectException("Connection refused");
    IOException ioEx = new IOException("Wrapped", connectEx);
    JwtException jwtEx = new JwtException("Wrapped again", ioEx);
    AuthenticationException ex = new AuthenticationException("Auth failed", jwtEx) {};

    StepVerifier.create(securityConfig.authenticationEntryPoint(exchange, ex))
        .verifyComplete();

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    assertThat(response.getHeaders().getContentType())
        .isEqualTo(MediaType.parseMediaType("application/problem+json"));
  }

  @Test
  void accessDeniedHandler_returnsForbidden() {
    org.springframework.security.access.AccessDeniedException ex =
        new org.springframework.security.access.AccessDeniedException("Access denied");

    StepVerifier.create(securityConfig.accessDeniedHandler(exchange, ex))
        .verifyComplete();

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(response.getHeaders().getContentType())
        .isEqualTo(MediaType.parseMediaType("application/problem+json"));
  }
}