package io.phoenixseal.gateway.realtime;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.CloseStatus;

/**
 * Central safety net for WebSocket lifecycle enforcement.
 *
 * <p>The handler also runs a per-session ping loop. This scanner ensures that a stalled handler or
 * scheduler cannot leave a dead or expired socket registered.
 */
@Component
public class WebSocketSessionReaper {

  private static final long KEEPALIVE_TIMEOUT_SECONDS = 60;
  private static final long IDLE_TIMEOUT_SECONDS = 120;

  private final WebSocketRegistry registry;
  private final ConnectionRateLimiter rateLimiter;
  private final MeterRegistry meterRegistry;

  /**
   * Creates the scheduled session reaper.
   *
   * @param registry active session registry
   * @param rateLimiter connection limiter
   * @param meterRegistry metrics registry
   */
  public WebSocketSessionReaper(
      WebSocketRegistry registry, ConnectionRateLimiter rateLimiter, MeterRegistry meterRegistry) {
    this.registry = registry;
    this.rateLimiter = rateLimiter;
    this.meterRegistry = meterRegistry;
  }

  /** Scans all registered sessions once per second. */
  @Scheduled(fixedDelayString = "${phoenixseal.realtime.websocket.reaper-interval-ms:1000}")
  public void reap() {
    Instant now = Instant.now();
    rateLimiter.purgeExpired();
    for (WebSocketSessionInfo info : registry.getAllSessions()) {
      Instant expiresAt = (Instant) info.session().getAttributes().get("ws_exp");
      if (expiresAt != null && !expiresAt.isAfter(now)) {
        close(info, 4401, "Token expired", "token_expiry_close");
      } else if (Duration.between(info.lastPongAt(), now).getSeconds()
          >= KEEPALIVE_TIMEOUT_SECONDS) {
        close(info, 4408, "Keepalive timeout", "keepalive.timeout");
      } else if (Duration.between(info.lastActivityAt(), now).getSeconds()
          >= IDLE_TIMEOUT_SECONDS) {
        close(info, 4400, "Idle timeout", "idle.close");
      }
    }
  }

  private void close(WebSocketSessionInfo info, int code, String reason, String meter) {
    registry.unregister(info);
    if (info.session().isOpen()) {
      info.session()
          .close(new CloseStatus(code, reason))
          .subscribe(
              null,
              error -> {
                // A disconnected peer is already reaped; close failure is harmless.
              });
    }
    meterRegistry.counter("phoenixseal.realtime." + meter).increment();
  }
}
