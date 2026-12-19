package io.phoenixseal.gateway.realtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import io.phoenixseal.contracts.problem.Problem;
import io.phoenixseal.gateway.SecurityConfig;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.WebSocketHandler;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Reactive WebSocket handler for the /ws endpoint. Handles authentication, keepalive, and message
 * routing using Spring WebFlux.
 */
@Component
public class ReactiveWebSocketHandler implements WebSocketHandler {

  private static final Logger log = LoggerFactory.getLogger(ReactiveWebSocketHandler.class);

  private static final String BEARER_PREFIX = "Bearer ";
  private static final int PING_INTERVAL_SECONDS = 30;
  private static final int MAX_MISSED_PONGS = 2;
  private static final int IDLE_TIMEOUT_SECONDS = 120;

  private final SecurityConfig securityConfig;
  private final WebSocketRegistry registry;
  private final MeterRegistry meterRegistry;
  private final ObjectMapper objectMapper = new ObjectMapper();

  /**
   * Creates the WebSocket handler.
   *
   * @param securityConfig JWT validation configuration
   * @param registry active session registry
   * @param meterRegistry metrics registry
   */
  public ReactiveWebSocketHandler(
      SecurityConfig securityConfig, WebSocketRegistry registry, MeterRegistry meterRegistry) {
    this.securityConfig = securityConfig;
    this.registry = registry;
    this.meterRegistry = meterRegistry;
  }

  @Override
  public Mono<Void> handle(WebSocketSession session) {
    // Authentication and rate limiting have already happened in the pre-upgrade WebFilter.
    String token = (String) session.getAttributes().get("ws_token");
    if (token == null) {
      return session.close(
          new org.springframework.web.reactive.socket.CloseStatus(4401, "Unauthenticated"));
    }
    String userId = (String) session.getAttributes().get("ws_user_id");
    String deviceId = (String) session.getAttributes().get("ws_device_id");
    Instant expiresAt = (Instant) session.getAttributes().get("ws_exp");
    if (userId == null || deviceId == null || expiresAt == null) {
      return session.close(
          new org.springframework.web.reactive.socket.CloseStatus(4401, "Invalid handshake"));
    }
    session.getAttributes().put("userId", userId);
    session.getAttributes().put("deviceId", deviceId);
    Instant now = Instant.now();
    WebSocketSessionInfo sessionInfo =
        new WebSocketSessionInfo(session, userId, deviceId, now, now, now);
    session.getAttributes().put("ws_session_info", sessionInfo);
    registry.register(sessionInfo);
    log.info("WebSocket connection established for userId={}, deviceId={}", userId, deviceId);

    Mono<Void> input =
        session
            .receive()
            .doOnNext(
                message -> {
                  Instant activity = Instant.now();
                  if (message.getType() == WebSocketMessage.Type.TEXT
                      && "pong".equals(message.getPayloadAsText())) {
                    registry.updateLastPong(userId, deviceId, activity);
                  } else {
                    registry.updateLastActivity(userId, deviceId, activity);
                  }
                })
            .then();
    Mono<Void> pingTask = sendPings(session);
    return Mono.zip(input, pingTask)
        .then()
        .onErrorResume(
            e -> {
              log.debug("WebSocket error: {}", e.getMessage());
              return Mono.empty();
            })
        .doFinally(signal -> cleanupSession(session).subscribe());
  }

  private Mono<Void> sendPings(WebSocketSession session) {
    return Flux.interval(
            java.time.Duration.ZERO, java.time.Duration.ofSeconds(PING_INTERVAL_SECONDS))
        .takeWhile(ignored -> session.isOpen())
        .concatMap(ignored -> session.send(Mono.just(session.textMessage("ping"))))
        .then();
  }

  private String extractToken(WebSocketSession session) {
    // Get Authorization header from handshake
    String authHeader = session.getHandshakeInfo().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
    if (authHeader != null && authHeader.startsWith(BEARER_PREFIX)) {
      return authHeader.substring(BEARER_PREFIX.length());
    }
    return null;
  }

  private Mono<Void> closeSession(WebSocketSession session, int code, String reason) {
    return session.close(new org.springframework.web.reactive.socket.CloseStatus(code, reason));
  }

  private Mono<Void> sendProblemAndClose(
      WebSocketSession session,
      HttpStatus status,
      String code,
      String detail,
      @Nullable Long retryAfter) {
    Problem problem = new Problem();
    problem.setType("urn:phoenixseal:problem:" + code);
    problem.setTitle(status.getReasonPhrase());
    problem.setStatus(status.value());
    problem.setInstance("/ws");
    problem.setCode(code);
    problem.setDetail(detail);

    try {
      String json = objectMapper.writeValueAsString(problem);
      return session
          .send(Mono.just(session.textMessage(json)))
          .then(closeSession(session, status.value(), detail));
    } catch (Exception e) {
      log.debug("Error sending problem and closing: {}", e.getMessage());
      return closeSession(session, status.value(), detail);
    }
  }

  private Mono<Void> cleanupSession(WebSocketSession session) {
    String userId = (String) session.getAttributes().get("userId");
    String deviceId = (String) session.getAttributes().get("deviceId");
    if (userId != null && deviceId != null) {
      WebSocketSessionInfo info =
          (WebSocketSessionInfo) session.getAttributes().get("ws_session_info");
      if (info != null) {
        registry.unregister(info);
      } else {
        registry.unregister(userId, deviceId);
      }
    }
    return Mono.empty();
  }

  private String sessionKey(String userId, String deviceId) {
    return userId + ":" + deviceId;
  }
}
