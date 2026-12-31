package io.phoenixseal.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerMapping;

/** Tests for {@link RequestLoggingFilter}. */
class RequestLoggingFilterTest {

  private final RequestLoggingFilter filter = new RequestLoggingFilter();
  private final Logger logger = (Logger) LoggerFactory.getLogger(RequestLoggingFilter.class);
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
  void logsMethodTemplatedPathStatusAndDurationWithoutQueryString() throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/messages");
    request.setQueryString("token=secret-query");
    request.setAttribute(
        HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/api/v1/messages");
    MockHttpServletResponse response = new MockHttpServletResponse();
    response.setStatus(201);
    FilterChain chain = (req, res) -> {};

    filter.doFilter(request, response, chain);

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
  void prefersTemplatedRoutePatternOverLiteralRequestUri() throws Exception {
    MockHttpServletRequest request =
        new MockHttpServletRequest("GET", "/api/v1/users/abc123/devices");
    request.setAttribute(
        HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/api/v1/users/{userId}/devices");
    MockHttpServletResponse response = new MockHttpServletResponse();
    response.setStatus(200);

    filter.doFilter(request, response, (req, res) -> {});

    assertThat(appender.list).hasSize(1);
    assertThat(appender.list.get(0).getFormattedMessage())
        .contains("path=/api/v1/users/{userId}/devices")
        .doesNotContain("abc123");
  }

  @Test
  void fallsBackToRequestUriWhenNoRoutePatternExists() throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/unmatched/path");
    MockHttpServletResponse response = new MockHttpServletResponse();
    response.setStatus(404);

    filter.doFilter(request, response, (req, res) -> {});

    assertThat(appender.list).hasSize(1);
    assertThat(appender.list.get(0).getFormattedMessage())
        .contains("method=GET")
        .contains("path=/unmatched/path")
        .contains("status=404");
  }

  @Test
  void logsRequestEvenWhenChainThrows() {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/boom");
    MockHttpServletResponse response = new MockHttpServletResponse();

    assertThatThrownBy(
            () ->
                filter.doFilter(
                    request,
                    response,
                    (req, res) -> {
                      throw new ServletException("boom");
                    }))
        .isInstanceOf(ServletException.class);

    assertThat(appender.list).hasSize(1);
    assertThat(appender.list.get(0).getFormattedMessage()).contains("path=/api/v1/boom");
  }
}
