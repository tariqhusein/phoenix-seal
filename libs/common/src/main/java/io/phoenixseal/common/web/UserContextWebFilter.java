package io.phoenixseal.common.web;

import io.phoenixseal.common.security.UserContext;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * WebFlux filter that extracts the trusted identity from the {@code X-User-Id} header
 * (set by the gateway after JWT validation) and populates the {@link UserContext}.
 *
 * <p>This filter must run on every downstream service. It <strong>never</strong> trusts
 * caller-supplied user identifiers from request body or query parameters.
 *
 * <p>The header format is either:
 * <ul>
 *   <li>{@code userId} for end-user calls</li>
 *   <li>{@code service:<clientId>} for service-to-service calls (see ADR-0003)</li>
 * </ul>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 50)
public class UserContextWebFilter implements WebFilter {

  private static final String X_USER_ID_HEADER = "X-User-Id";
  private static final String X_CORRELATION_ID_HEADER = "X-Correlation-Id";

  @Override
  public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
    String userId = exchange.getRequest().getHeaders().getFirst(X_USER_ID_HEADER);
    String correlationId = exchange.getRequest().getHeaders().getFirst(X_CORRELATION_ID_HEADER);

    if (userId != null && !userId.isBlank()) {
      if (correlationId == null || correlationId.isBlank()) {
        correlationId = java.util.UUID.randomUUID().toString();
      }
      UserContext.set(userId, correlationId);
    }

    return chain.filter(exchange).doFinally(signal -> UserContext.clear());
  }
}