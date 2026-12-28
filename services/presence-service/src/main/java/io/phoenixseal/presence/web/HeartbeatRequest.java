package io.phoenixseal.presence.web;

import java.util.Optional;

/**
 * Request body for device heartbeat endpoint. TTL bounds are enforced by {@code HeartbeatService}
 * (Jakarta Bean Validation cannot apply numeric constraints to an {@code Optional} wrapper).
 */
public record HeartbeatRequest(Optional<Integer> ttlSeconds) {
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
