package io.phoenixseal.common.web;

import io.phoenixseal.common.security.UserContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Spring MVC interceptor that extracts the trusted identity from the {@code X-User-Id} header
 * (set by the gateway after JWT validation) and populates the {@link UserContext}.
 *
 * <p>This interceptor must be registered on every downstream servlet-based service.
 * It <strong>never</strong> trusts caller-supplied user identifiers from request body
 * or query parameters.
 *
 * <p>The header format is either:
 * <ul>
 *   <li>{@code userId} for end-user calls</li>
 *   <li>{@code service:<clientId>} for service-to-service calls (see ADR-0003)</li>
 * </ul>
 */
@Component
public class UserContextHandlerInterceptor implements HandlerInterceptor {

  private static final String X_USER_ID_HEADER = "X-User-Id";
  private static final String X_CORRELATION_ID_HEADER = "X-Correlation-Id";

  @Override
  public boolean preHandle(HttpServletRequest request, HttpServletResponse response,
      Object handler) {
    String userId = request.getHeader(X_USER_ID_HEADER);
    String correlationId = request.getHeader(X_CORRELATION_ID_HEADER);

    if (userId != null && !userId.isBlank()) {
      if (correlationId == null || correlationId.isBlank()) {
        correlationId = java.util.UUID.randomUUID().toString();
      }
      UserContext.set(userId, correlationId);
    }
    return true;
  }

  @Override
  public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                              Object handler, @Nullable Exception ex) {
    UserContext.clear();
  }
}