package io.phoenixseal.presence.web;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.Optional;

/** Request body for device heartbeat endpoint. */
public record HeartbeatRequest(
    @Min(value = 1, message = "TTL must be at least 1 second")
        @Max(value = 300, message = "TTL must not exceed 300 seconds")
        Optional<Integer> ttlSeconds) {
  /**
   * Returns the requested TTL, falling back to the provided default.
   *
   * @param defaultTtl the default TTL in seconds
   * @return the effective TTL in seconds
   */
  public int getTtlSecondsOrDefault(int defaultTtl) {
    return ttlSeconds.orElse(defaultTtl);
  }
}
