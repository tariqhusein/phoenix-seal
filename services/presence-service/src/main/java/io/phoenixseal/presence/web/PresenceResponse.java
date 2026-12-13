package io.phoenixseal.presence.web;

import java.time.Instant;
import java.util.UUID;

/** Response for user presence query. lastSeenAt is only present when presence is OFFLINE. */
public record PresenceResponse(
    UUID userId,
    String presence, // ONLINE or OFFLINE
    Instant lastSeenAt) {

  /**
   * Creates an ONLINE presence response.
   *
   * @param userId the user ID
   * @return PresenceResponse with ONLINE status
   */
  public static PresenceResponse online(UUID userId) {
    return new PresenceResponse(userId, "ONLINE", null);
  }

  /**
   * Creates an OFFLINE presence response.
   *
   * @param userId the user ID
   * @param lastSeenAt the last seen timestamp
   * @return PresenceResponse with OFFLINE status
   */
  public static PresenceResponse offline(UUID userId, Instant lastSeenAt) {
    return new PresenceResponse(userId, "OFFLINE", lastSeenAt);
  }
}
