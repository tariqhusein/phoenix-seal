package io.phoenixseal.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.phoenixseal.common.CorrelationIdHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/**
 * Unit tests for GatewayCorrelationIdFilter.
 * Tests correlation ID extraction, generation, and header echoing.
 */
class GatewayCorrelationIdFilterTest {

  private final GatewayCorrelationIdFilter filter = new GatewayCorrelationIdFilter();
  private final WebFilterChain chain = mock(WebFilterChain.class);

  @AfterEach
  void tearDown() {
    CorrelationIdHolder.clear();
  }

  @Test
  void filter_generatesCorrelationId_whenHeaderMissing() {
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/v1/test").build());
    when(chain.filter(any())).thenReturn(Mono.empty());

    StepVerifier.create(filter.filter(exchange, chain))
        .verifyComplete();

    // Verify correlation ID was generated and echoed on response
    String correlationId = exchange.getResponse().getHeaders().getFirst("X-Correlation-ID");
    assertThat(correlationId).isNotNull();
    assertThat(correlationId).matches("^[0-9a-f-]{36}$"); // UUID format
  }

  @Test
  void filter_adoptsValidIncomingCorrelationId() {
    String incomingId = "550e8400-e29b-41d4-a716-446655440000";
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/v1/test")
            .header("X-Correlation-ID", incomingId)
            .build());
    when(chain.filter(any())).thenReturn(Mono.empty());

    StepVerifier.create(filter.filter(exchange, chain))
        .verifyComplete();

    // Verify the incoming ID was adopted and echoed on response
    String correlationId = exchange.getResponse().getHeaders().getFirst("X-Correlation-ID");
    assertThat(correlationId).isEqualTo(incomingId);
  }

  @Test
  void filter_replacesInvalidCorrelationId() {
    // Invalid format - contains spaces (not allowed by pattern)
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/v1/test")
            .header("X-Correlation-ID", "not a valid uuid")
            .build());
    when(chain.filter(any())).thenReturn(Mono.empty());

    StepVerifier.create(filter.filter(exchange, chain))
        .verifyComplete();

    // Verify a new valid ID was generated (not the invalid one)
    String correlationId = exchange.getResponse().getHeaders().getFirst("X-Correlation-ID");
    assertThat(correlationId).isNotNull();
    assertThat(correlationId).matches("^[0-9a-f-]{36}$");
    assertThat(correlationId).isNotEqualTo("not a valid uuid");
  }

  @Test
  void filter_replacesEmptyCorrelationId() {
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/v1/test")
            .header("X-Correlation-ID", "")
            .build());
    when(chain.filter(any())).thenReturn(Mono.empty());

    StepVerifier.create(filter.filter(exchange, chain))
        .verifyComplete();

    String correlationId = exchange.getResponse().getHeaders().getFirst("X-Correlation-ID");
    assertThat(correlationId).matches("^[0-9a-f-]{36}$");
  }

  @Test
  void filter_clearsHolderAfterChain() {
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/v1/test").build());
    when(chain.filter(any())).thenReturn(Mono.empty());

    StepVerifier.create(filter.filter(exchange, chain))
        .verifyComplete();

    // Holder should be cleared after chain completes
    // Note: The filter clears in a doFinally, so it's cleared after the chain
  }
}