package io.phoenixseal.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.reactive.HandlerMapping;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/** Tests for {@link ReactiveRequestLoggingFilter}. */
class ReactiveRequestLoggingFilterTest {

  private final ReactiveRequestLoggingFilter filter = new ReactiveRequestLoggingFilter();
  private final Logger logger =
      (Logger) LoggerFactory.getLogger(ReactiveRequestLoggingFilter.class);
  private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

  @BeforeEach
  void setUp() {
    appender.start();
    logger.addAppender(appender);
  }

  @AfterEach
  void tearDown() {
    logger.detachAppender(appender);
  }

  @Test
  void logsMethodTemplatedPathStatusAndDurationWithoutQueryString() {
    MockServerWebExchange exchange =
        MockServerWebExchange.from(
            MockServerHttpRequest.post("/api/v1/messages?token=secret-query").build());
    exchange
        .getAttributes()
        .put(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/api/v1/messages");
    exchange.getResponse().setStatusCode(HttpStatus.CREATED);

    StepVerifier.create(filter.filter(exchange, ex -> Mono.empty())).verifyComplete();

    assertThat(appender.list).hasSize(1);
    ILoggingEvent event = appender.list.get(0);
    assertThat(event.getLevel()).isEqualTo(Level.INFO);
    assertThat(event.getFormattedMessage())
        .startsWith("http_request method=POST")
        .contains("path=/api/v1/messages")
        .contains("status=201")
        .containsPattern("durationMs=\\d+")
        .doesNotContain("secret-query");
  }

  @Test
  void fallsBackToRequestPathWhenNoRoutePatternExists() {
    MockServerWebExchange exchange =
        MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/unmatched?x=1").build());
    exchange.getResponse().setStatusCode(HttpStatus.NOT_FOUND);

    StepVerifier.create(filter.filter(exchange, ex -> Mono.empty())).verifyComplete();

    assertThat(appender.list).hasSize(1);
    assertThat(appender.list.get(0).getFormattedMessage())
        .contains("method=GET")
        .contains("path=/api/v1/unmatched")
        .contains("status=404")
        .doesNotContain("x=1");
  }

  @Test
  void logsRequestEvenWhenChainFails() {
    MockServerWebExchange exchange =
        MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/boom").build());

    StepVerifier.create(
            filter.filter(exchange, ex -> Mono.error(new IllegalStateException("boom"))))
        .expectError(IllegalStateException.class)
        .verify();

    assertThat(appender.list).hasSize(1);
    assertThat(appender.list.get(0).getFormattedMessage()).contains("path=/api/v1/boom");
  }

  @Test
  void runsAfterGatewayCorrelationFilter() {
    assertThat(filter.getOrder()).isEqualTo(Ordered.HIGHEST_PRECEDENCE + 20);
    assertThat(filter.getOrder()).isGreaterThan(Ordered.HIGHEST_PRECEDENCE);
  }
}
