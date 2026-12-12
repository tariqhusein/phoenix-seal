package io.phoenixseal.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import io.phoenixseal.common.security.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/**
 * Tests for UserContextWebFilter.
 */
class UserContextWebFilterTest {

  private final UserContextWebFilter filter = new UserContextWebFilter();

  @AfterEach
  void tearDown() {
    UserContext.clear();
  }

  @Test
  void filterSetsUserContextFromHeader() {
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/v1/test")
            .header("X-User-Id", "user-123")
            .header("X-Correlation-Id", "corr-456")
            .build());

    // Use a custom chain that captures the context during execution
    WebFilterChain capturingChain = ex -> {
      // Verify context is set during chain execution
      assertThat(UserContext.getUserId()).isEqualTo("user-123");
      assertThat(UserContext.getCorrelationId()).isEqualTo("corr-456");
      return Mono.empty();
    };

    StepVerifier.create(filter.filter(exchange, capturingChain))
        .verifyComplete();

    // After chain completes, context should be cleared
    assertThat(UserContext.getUserId()).isNull();
    assertThat(UserContext.getCorrelationId()).isNull();
  }

  @Test
  void filterGeneratesCorrelationIdWhenMissing() {
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/v1/test")
            .header("X-User-Id", "user-123")
            .build());

    WebFilterChain capturingChain = ex -> {
      assertThat(UserContext.getUserId()).isEqualTo("user-123");
      assertThat(UserContext.getCorrelationId()).isNotNull();
      assertThat(UserContext.getCorrelationId()).matches("^[0-9a-f-]{36}$");
      return Mono.empty();
    };

    StepVerifier.create(filter.filter(exchange, capturingChain))
        .verifyComplete();

    // Context should be cleared after chain
    assertThat(UserContext.getUserId()).isNull();
  }

  @Test
  void filterDoesNotSetContextWhenHeaderMissing() {
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/v1/test").build());

    WebFilterChain capturingChain = ex -> {
      assertThat(UserContext.getUserId()).isNull();
      assertThat(UserContext.getCorrelationId()).isNull();
      return Mono.empty();
    };

    StepVerifier.create(filter.filter(exchange, capturingChain))
        .verifyComplete();

    assertThat(UserContext.getUserId()).isNull();
  }

  @Test
  void filterDoesNotSetContextWhenHeaderEmpty() {
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/v1/test")
            .header("X-User-Id", "")
            .build());

    WebFilterChain capturingChain = ex -> {
      assertThat(UserContext.getUserId()).isNull();
      return Mono.empty();
    };

    StepVerifier.create(filter.filter(exchange, capturingChain))
        .verifyComplete();

    assertThat(UserContext.getUserId()).isNull();
  }

  @Test
  void filterClearsContextAfterChain() {
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/v1/test")
            .header("X-User-Id", "user-123")
            .build());

    WebFilterChain capturingChain = ex -> {
      assertThat(UserContext.getUserId()).isEqualTo("user-123");
      return Mono.empty();
    };

    StepVerifier.create(filter.filter(exchange, capturingChain))
        .verifyComplete();

    // Context should be cleared after chain completes
    assertThat(UserContext.getUserId()).isNull();
  }

  @Test
  void filterHandlesServicePrincipalFormat() {
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/v1/test")
            .header("X-User-Id", "service:message-service")
            .build());

    WebFilterChain capturingChain = ex -> {
      assertThat(UserContext.getUserId()).isEqualTo("service:message-service");
      return Mono.empty();
    };

    StepVerifier.create(filter.filter(exchange, capturingChain))
        .verifyComplete();

    assertThat(UserContext.getUserId()).isNull(); // cleared after
  }
}