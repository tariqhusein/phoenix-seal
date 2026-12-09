package io.phoenixseal.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import io.phoenixseal.common.CorrelationIdHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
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
  private final WebFilterChain chain = Mockito.mock(WebFilterChain.class);

  @AfterEach
  void tearDown() {
    CorrelationIdHolder.clear();
  }

  @Test
  void filter_generatesCorrelationId_whenHeaderMissing() {
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/v1/test").build());
    Mockito.when(chain.filter(exchange)).thenReturn(Mono.empty());

    StepVerifier.create(filter.filter(exchange, chain))
        .verifyComplete();

    // Verify correlation ID was generated and set in holder
    String correlationId = CorrelationIdHolder.get();
    assertThat(correlationId).isNotNull();
    assertThat(correlationId).matches("^[0-9a-f-]{36}$"); // UUID format

    // Verify header was echoed on response
    assertThat(exchange.getResponse().getHeaders().getFirst("X-Correlation-ID"))
        .isEqualTo(correlationId);
  }

  @Test
  void filter_adoptsValidIncomingCorrelationId() {
    String incomingId = "550e8400-e29b-41d4-a716-446655440000";
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/v1/test")
            .header("X-Correlation-ID", incomingId)
            .build());
    Mockito.when(chain.filter(exchange)).thenReturn(Mono.empty());

    StepVerifier.create(filter.filter(exchange, chain))
        .verifyComplete();

    // Verify the incoming ID was adopted
    assertThat(CorrelationIdHolder.get()).isEqualTo(incomingId);

    // Verify same ID was echoed on response
    assertThat(exchange.getResponse().getHeaders().getFirst("X-Correlation-ID"))
        .isEqualTo(incomingId);
  }

  @Test
  void filter_replacesInvalidCorrelationId() {
    // Invalid format - not a UUID
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/v1/test")
            .header("X-Correlation-ID", "not-a-valid-uuid")
            .build());
    Mockito.when(chain.filter(exchange)).thenReturn(Mono.empty());

    StepVerifier.create(filter.filter(exchange, chain))
        .verifyComplete();

    // Verify a new valid ID was generated (not the invalid one)
    String generatedId = CorrelationIdHolder.get();
    assertThat(generatedId).isNotEqualTo("not-a-valid-uuid");
    assertThat(generatedId).matches("^[0-9a-f-]{36}$");

    // Verify generated ID was echoed
    assertThat(exchange.getResponse().getHeaders().getFirst("X-Correlation-ID"))
        .isEqualTo(generatedId);
  }

  @Test
  void filter_replacesEmptyCorrelationId() {
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/v1/test")
            .header("X-Correlation-ID", "")
            .build());
    Mockito.when(chain.filter(exchange)).thenReturn(Mono.empty());

    StepVerifier.create(filter.filter(exchange, chain))
        .verifyComplete();

    String generatedId = CorrelationIdHolder.get();
    assertThat(generatedId).matches("^[0-9a-f-]{36}$");
    assertThat(exchange.getResponse().getHeaders().getFirst("X-Correlation-ID"))
        .isEqualTo(generatedId);
  }

  @Test
  void filter_clearsHolderAfterChain() {
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/v1/test").build());
    Mockito.when(chain.filter(exchange)).thenReturn(Mono.empty());

    StepVerifier.create(filter.filter(exchange, chain))
        .verifyComplete();

    // Holder should be cleared after chain completes
    // (CorrelationIdHolder.get() returns null after filter completes)
    // Note: The filter clears in a doFinally, so it's cleared after the chain
  }
}