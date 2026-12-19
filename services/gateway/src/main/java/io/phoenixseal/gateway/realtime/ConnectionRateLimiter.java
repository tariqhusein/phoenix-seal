package io.phoenixseal.gateway.realtime;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Rate limiter for WebSocket connection attempts. Rolling window: max 10 attempts per 60 seconds
 * per (userId, deviceId).
 */
@Component
public class ConnectionRateLimiter {

  private static final Logger log = LoggerFactory.getLogger(ConnectionRateLimiter.class);

  private final int maxAttempts;
  private final long windowSeconds;
  private final MeterRegistry meterRegistry;
  private final Map<String, CopyOnWriteArrayList<Long>> attempts = new ConcurrentHashMap<>();

  /**
   * Creates a rolling-window connection limiter.
   *
   * @param maxAttempts maximum attempts in a window
   * @param windowSeconds rolling window duration
   * @param meterRegistry metrics registry
   */
  public ConnectionRateLimiter(
      @org.springframework.beans.factory.annotation.Value(
              "${phoenixseal.realtime.rate-limit.max-attempts:10}")
          int maxAttempts,
      @org.springframework.beans.factory.annotation.Value(
              "${phoenixseal.realtime.rate-limit.window-seconds:60}")
          long windowSeconds,
      MeterRegistry meterRegistry) {
    this.maxAttempts = maxAttempts;
    this.windowSeconds = windowSeconds;
    this.meterRegistry = meterRegistry;
  }

  /**
   * Checks if a connection attempt is allowed and records it.
   *
   * @param userId the user ID
   * @param deviceId the device ID
   * @return true if allowed, false if rate limited
   */
  public synchronized boolean tryAcquire(String userId, String deviceId) {
    String key = userId + ":" + deviceId;
    long now = Instant.now().getEpochSecond();
    long windowStart = now - windowSeconds;

    CopyOnWriteArrayList<Long> list =
        attempts.computeIfAbsent(key, k -> new CopyOnWriteArrayList<>());

    // Remove old attempts outside the window
    list.removeIf(t -> t < windowStart);

    if (list.size() >= maxAttempts) {
      log.warn(
          "Rate limited connection attempt for userId={}, deviceId={}, attempts={}/{}",
          userId,
          deviceId,
          list.size(),
          maxAttempts);
      meterRegistry.counter("phoenixseal.realtime.rate_limit.refused").increment();
      return false;
    }

    list.add(now);
    log.debug(
        "Allowed connection attempt for userId={}, deviceId={}, attempts={}/{}",
        userId,
        deviceId,
        list.size(),
        maxAttempts);
    return true;
  }

  /** Removes expired buckets so rejected or abandoned devices do not leak memory. */
  public synchronized void purgeExpired() {
    long cutoff = Instant.now().getEpochSecond() - windowSeconds;
    attempts
        .entrySet()
        .removeIf(
            entry -> {
              entry.getValue().removeIf(timestamp -> timestamp < cutoff);
              return entry.getValue().isEmpty();
            });
  }

  /** Gets the retry-after seconds for a rate limited key. */
  public long getRetryAfterSeconds(String userId, String deviceId) {
    String key = userId + ":" + deviceId;
    CopyOnWriteArrayList<Long> list = attempts.get(key);
    if (list == null || list.isEmpty()) {
      return 0;
    }
    long oldest = list.stream().min(Long::compare).orElse(Instant.now().getEpochSecond());
    return Math.max(1, (oldest + windowSeconds) - Instant.now().getEpochSecond());
  }
}
