package io.phoenixseal.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import io.phoenixseal.common.security.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * Tests for UserContextHandlerInterceptor.
 */
class UserContextHandlerInterceptorTest {

  private final UserContextHandlerInterceptor interceptor = new UserContextHandlerInterceptor();
  private final MockHttpServletRequest request = new MockHttpServletRequest();
  private final MockHttpServletResponse response = new MockHttpServletResponse();

  @AfterEach
  void tearDown() {
    UserContext.clear();
  }

  @Test
  void preHandleSetsUserContextFromHeader() {
    request.addHeader("X-User-Id", "user-123");
    request.addHeader("X-Correlation-Id", "corr-456");

    boolean result = interceptor.preHandle(request, response, null);

    assertThat(result).isTrue();
    assertThat(UserContext.getUserId()).isEqualTo("user-123");
    assertThat(UserContext.getCorrelationId()).isEqualTo("corr-456");
  }

  @Test
  void preHandleGeneratesCorrelationIdWhenMissing() {
    request.addHeader("X-User-Id", "user-123");

    boolean result = interceptor.preHandle(request, response, null);

    assertThat(result).isTrue();
    assertThat(UserContext.getUserId()).isEqualTo("user-123");
    assertThat(UserContext.getCorrelationId()).isNotNull();
    assertThat(UserContext.getCorrelationId()).matches("^[0-9a-f-]{36}$");
  }

  @Test
  void preHandleDoesNotSetContextWhenHeaderMissing() {
    // No headers

    boolean result = interceptor.preHandle(request, response, null);

    assertThat(result).isTrue();
    assertThat(UserContext.getUserId()).isNull();
    assertThat(UserContext.getCorrelationId()).isNull();
  }

  @Test
  void preHandleDoesNotSetContextWhenHeaderEmpty() {
    request.addHeader("X-User-Id", "");

    boolean result = interceptor.preHandle(request, response, null);

    assertThat(result).isTrue();
    assertThat(UserContext.getUserId()).isNull();
  }

  @Test
  void afterCompletionClearsContext() {
    // First set context via preHandle
    request.addHeader("X-User-Id", "user-123");
    interceptor.preHandle(request, response, null);

    assertThat(UserContext.getUserId()).isEqualTo("user-123");

    // Then call afterCompletion
    interceptor.afterCompletion(request, response, null, null);

    assertThat(UserContext.getUserId()).isNull();
    assertThat(UserContext.getCorrelationId()).isNull();
  }

  @Test
  void preHandleHandlesServicePrincipalFormat() {
    request.addHeader("X-User-Id", "service:notification-service");

    boolean result = interceptor.preHandle(request, response, null);

    assertThat(result).isTrue();
    assertThat(UserContext.getUserId()).isEqualTo("service:notification-service");
  }
}