package io.phoenixseal.contracts.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Event emitted when a user's presence changes (ONLINE <-> OFFLINE).
 * Published to topic: presence.events
 * Event type: user.presence.v1
 */
public record UserPresenceV1(
    UUID userId,
    String newPresence, // ONLINE or OFFLINE
    Instant changedAt
) {
}
