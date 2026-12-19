package io.phoenixseal.gateway.realtime;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.WebSocketSession;

/**
 * Registry for WebSocket sessions. Enforces one socket per device. New connections atomically
 * replace old ones.
 */
@Component
public class WebSocketRegistry {

  private static final Logger log = LoggerFactory.getLogger(WebSocketRegistry.class);

  private final Map<String, WebSocketSessionInfo> sessions = new ConcurrentHashMap<>();
  private final MeterRegistry meterRegistry;
  private final AtomicInteger activeSockets = new AtomicInteger(0);
  private final AtomicInteger maxPerDevice = new AtomicInteger(0);

  /** Creates a registry backed by the supplied metrics registry. */
  public WebSocketRegistry(MeterRegistry meterRegistry) {
    this.meterRegistry = meterRegistry;
    Gauge.builder("phoenixseal.realtime.sockets.active", activeSockets, AtomicInteger::get)
        .description("Number of active WebSocket connections")
        .register(meterRegistry);
    Gauge.builder("phoenixseal.realtime.sockets.per_device.max", maxPerDevice, AtomicInteger::get)
        .description("Maximum sockets per device (should always be 1)")
        .register(meterRegistry);
  }

  /**
   * Registers a new session, replacing any existing session for the same device.
   *
   * @param sessionInfo the new session info
   * @return the replaced session info, or null if none
   */
  public synchronized WebSocketSessionInfo register(WebSocketSessionInfo sessionInfo) {
    String key = sessionKey(sessionInfo.userId(), sessionInfo.deviceId());
    WebSocketSessionInfo replaced = sessions.put(key, sessionInfo);

    if (replaced != null) {
      log.info(
          "Replaced existing WebSocket session for userId={}, deviceId={}",
          sessionInfo.userId(),
          sessionInfo.deviceId());
      // Close the old session with code 4409 (replaced)
      closeSessionQuietly(replaced.session(), 4409, "Replaced by new connection");
    }

    if (replaced == null) {
      activeSockets.incrementAndGet();
    }
    maxPerDevice.set(sessions.isEmpty() ? 0 : 1);

    log.debug(
        "Registered WebSocket session for userId={}, deviceId={}, active={}",
        sessionInfo.userId(),
        sessionInfo.deviceId(),
        activeSockets.get());

    return replaced;
  }

  /**
   * Unregisters a session.
   *
   * @param userId the user ID
   * @param deviceId the device ID
   * @return the removed session info, or null if not found
   */
  public synchronized WebSocketSessionInfo unregister(String userId, String deviceId) {
    String key = sessionKey(userId, deviceId);
    WebSocketSessionInfo removed = sessions.remove(key);

    if (removed != null) {
      activeSockets.decrementAndGet();
      maxPerDevice.set(sessions.isEmpty() ? 0 : 1);
      log.debug(
          "Unregistered WebSocket session for userId={}, deviceId={}, active={}",
          userId,
          deviceId,
          activeSockets.get());
    }

    return removed;
  }

  /**
   * Removes only this session, so late cleanup cannot remove its replacement.
   *
   * @param sessionInfo session to remove
   * @return removed session, or null
   */
  public synchronized WebSocketSessionInfo unregister(WebSocketSessionInfo sessionInfo) {
    String key = sessionKey(sessionInfo.userId(), sessionInfo.deviceId());
    if (sessions.get(key) != sessionInfo) {
      return null;
    }
    return unregister(sessionInfo.userId(), sessionInfo.deviceId());
  }

  /** Gets a session by user ID and device ID. */
  public WebSocketSessionInfo get(String userId, String deviceId) {
    return sessions.get(sessionKey(userId, deviceId));
  }

  /** Checks if a session exists for the given user and device. */
  public boolean hasSession(String userId, String deviceId) {
    return sessions.containsKey(sessionKey(userId, deviceId));
  }

  /** Gets all sessions for a user. */
  public java.util.Collection<WebSocketSessionInfo> getSessionsForUser(String userId) {
    return sessions.values().stream().filter(s -> s.userId().equals(userId)).toList();
  }

  /** Gets all active sessions. */
  public java.util.Collection<WebSocketSessionInfo> getAllSessions() {
    return sessions.values();
  }

  /** Updates the last pong time for a session. */
  public void updateLastPong(String userId, String deviceId, Instant lastPongAt) {
    String key = sessionKey(userId, deviceId);
    WebSocketSessionInfo existing = sessions.get(key);
    if (existing != null) {
      sessions.put(key, existing.withLastPongAt(lastPongAt));
    }
  }

  /** Updates the last activity time for a session. */
  public void updateLastActivity(String userId, String deviceId, Instant lastActivityAt) {
    String key = sessionKey(userId, deviceId);
    WebSocketSessionInfo existing = sessions.get(key);
    if (existing != null) {
      sessions.put(key, existing.withLastActivityAt(lastActivityAt));
    }
  }

  /** Closes a session quietly. */
  private void closeSessionQuietly(WebSocketSession session, int closeCode, String reason) {
    try {
      if (session.isOpen()) {
        session
            .close(new org.springframework.web.reactive.socket.CloseStatus(closeCode, reason))
            .subscribe(null, error -> log.debug("Error closing WebSocket session", error));
      }
    } catch (Exception e) {
      log.debug("Error closing WebSocket session: {}", e.getMessage());
    }
  }

  private static String sessionKey(String userId, String deviceId) {
    return userId + ":" + deviceId;
  }
}
