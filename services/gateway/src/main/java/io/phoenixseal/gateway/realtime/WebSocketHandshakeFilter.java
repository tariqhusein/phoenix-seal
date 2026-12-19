package io.phoenixseal.gateway.realtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.contracts.problem.Problem;
import io.phoenixseal.gateway.SecurityConfig;
import java.util.Objects;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Authenticates and rate-limits WebSocket handshakes before the upgrade response is sent.
 *
 * <p>Handshake attributes are copied by {@code HandshakeWebSocketService} into the {@code
 * WebSocketSession}, where the handler uses them without doing a second authentication or
 * subscription decision.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class WebSocketHandshakeFilter implements WebFilter {

  private static final String WS_PATH = "/ws";
  private static final String BEARER_PREFIX = "Bearer ";
  private static final String PROBLEM_MEDIA_TYPE = "application/problem+json";

  private final SecurityConfig securityConfig;
  private final ConnectionRateLimiter rateLimiter;
  private final ObjectMapper objectMapper;

  /**
   * Creates the pre-upgrade handshake filter.
   *
   * @param securityConfig JWT validation configuration
   * @param rateLimiter connection limiter
   * @param objectMapper problem response mapper
   */
  public WebSocketHandshakeFilter(
      SecurityConfig securityConfig, ConnectionRateLimiter rateLimiter, ObjectMapper objectMapper) {
    this.securityConfig = securityConfig;
    this.rateLimiter = rateLimiter;
    this.objectMapper = objectMapper;
  }

  @Override
  public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
    if (!WS_PATH.equals(exchange.getRequest().getPath().value())) {
      return chain.filter(exchange);
    }

    String authorization = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
    if (authorization == null
        || !authorization.startsWith(BEARER_PREFIX)
        || authorization.length() == BEARER_PREFIX.length()) {
      securityConfig.recordWebSocketAuthRefusal();
      return writeProblem(
          exchange, HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Authentication required", null);
    }

    String token = authorization.substring(BEARER_PREFIX.length()).trim();
    return securityConfig
        .validateWebSocketToken(exchange, token)
        .flatMap(
            auth -> {
              if (!rateLimiter.tryAcquire(auth.userId(), auth.deviceId())) {
                return writeProblem(
                    exchange,
                    HttpStatus.TOO_MANY_REQUESTS,
                    "rate-limited",
                    "Too many WebSocket connection attempts",
                    Math.toIntExact(
                        rateLimiter.getRetryAfterSeconds(auth.userId(), auth.deviceId())));
              }

              exchange.getAttributes().put("ws_token", token);
              exchange.getAttributes().put("ws_user_id", auth.userId());
              exchange.getAttributes().put("ws_device_id", auth.deviceId());
              exchange.getAttributes().put("ws_exp", auth.expiresAt());
              return chain.filter(exchange);
            })
        .onErrorResume(
            SecurityConfig.WsAuthException.class,
            error ->
                writeProblem(
                    exchange,
                    error.getStatus(),
                    error.getCode(),
                    error.getMessage(),
                    error.getRetryAfter()));
  }

  private Mono<Void> writeProblem(
      ServerWebExchange exchange,
      HttpStatus status,
      String code,
      String detail,
      Integer retryAfter) {
    if (exchange.getResponse().isCommitted()) {
      return Mono.empty();
    }
    Problem problem = new Problem();
    problem.setType("urn:phoenixseal:problem:" + code);
    problem.setTitle(status.getReasonPhrase());
    problem.setStatus(status.value());
    problem.setInstance(WS_PATH);
    problem.setCode(code);
    problem.setDetail(Objects.requireNonNullElse(detail, status.getReasonPhrase()));
    exchange.getResponse().setStatusCode(status);
    exchange
        .getResponse()
        .getHeaders()
        .setContentType(MediaType.parseMediaType(PROBLEM_MEDIA_TYPE));
    if (retryAfter != null) {
      exchange.getResponse().getHeaders().set("Retry-After", String.valueOf(retryAfter));
    }
    try {
      byte[] body = objectMapper.writeValueAsBytes(problem);
      return exchange
          .getResponse()
          .writeWith(Mono.just(exchange.getResponse().bufferFactory().wrap(body)));
    } catch (Exception exception) {
      return Mono.error(exception);
    }
  }
}
