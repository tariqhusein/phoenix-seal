package io.phoenixseal.gateway.realtime;

import java.time.Instant;
import org.springframework.web.reactive.socket.WebSocketSession;

/** Information about a connected WebSocket session. */
public record WebSocketSessionInfo(
    WebSocketSession session,
    String userId,
    String deviceId,
    Instant connectedAt,
    Instant lastPongAt,
    Instant lastActivityAt) {
  /** Returns a copy with an updated pong timestamp. */
  public WebSocketSessionInfo withLastPongAt(Instant lastPongAt) {
    return new WebSocketSessionInfo(
        session, userId, deviceId, connectedAt, lastPongAt, lastActivityAt);
  }

  /** Returns a copy with an updated activity timestamp. */
  public WebSocketSessionInfo withLastActivityAt(Instant lastActivityAt) {
    return new WebSocketSessionInfo(
        session, userId, deviceId, connectedAt, lastPongAt, lastActivityAt);
  }
}
