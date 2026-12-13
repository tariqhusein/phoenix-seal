package io.phoenixseal.presence.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PresenceModelTest {

  @Test
  void deviceHeartbeatRoundTripsItsState() {
    UUID deviceId = UUID.randomUUID();
    UUID userId = UUID.randomUUID();
    Instant receivedAt = Instant.parse("2026-01-01T00:00:00Z");

    DeviceHeartbeat heartbeat = new DeviceHeartbeat(deviceId, userId, receivedAt, 60);

    assertThat(heartbeat.getDeviceId()).isEqualTo(deviceId);
    assertThat(heartbeat.getUserId()).isEqualTo(userId);
    assertThat(heartbeat.getReceivedAt()).isEqualTo(receivedAt);
    assertThat(heartbeat.getTtlSeconds()).isEqualTo(60);
    assertThat(heartbeat.getCreatedAt()).isNotNull();
    assertThat(heartbeat.getUpdatedAt()).isNotNull();
    assertThat(heartbeat.isValid(receivedAt.plusSeconds(30))).isTrue();
    assertThat(heartbeat.isValid(receivedAt.plusSeconds(61))).isFalse();
  }

  @Test
  void deviceHeartbeatSettersReplaceValues() {
    DeviceHeartbeat heartbeat = new DeviceHeartbeat();
    UUID deviceId = UUID.randomUUID();
    UUID userId = UUID.randomUUID();
    Instant receivedAt = Instant.now();
    Instant createdAt = Instant.now().minusSeconds(10);

    heartbeat.setDeviceId(deviceId);
    heartbeat.setUserId(userId);
    heartbeat.setReceivedAt(receivedAt);
    heartbeat.setTtlSeconds(120);
    heartbeat.setCreatedAt(createdAt);
    heartbeat.setUpdatedAt(createdAt);

    assertThat(heartbeat.getDeviceId()).isEqualTo(deviceId);
    assertThat(heartbeat.getUserId()).isEqualTo(userId);
    assertThat(heartbeat.getReceivedAt()).isEqualTo(receivedAt);
    assertThat(heartbeat.getTtlSeconds()).isEqualTo(120);
    assertThat(heartbeat.getCreatedAt()).isEqualTo(createdAt);
    assertThat(heartbeat.getUpdatedAt()).isEqualTo(createdAt);
  }

  @Test
  void userPresenceStateStartsFromConstructor() {
    UUID userId = UUID.randomUUID();
    Instant now = Instant.now();

    UserPresenceState state = new UserPresenceState(userId, "ONLINE", now);

    assertThat(state.getUserId()).isEqualTo(userId);
    assertThat(state.getPresence()).isEqualTo("ONLINE");
    assertThat(state.getLastEmittedAt()).isEqualTo(now);
    assertThat(state.getLastDerivedAt()).isEqualTo(now);
    assertThat(state.getConsecutiveSameStateCount()).isEqualTo(1);
    assertThat(state.getUpdatedAt()).isEqualTo(now);
    assertThat(state.isTransition("OFFLINE")).isTrue();
    assertThat(state.isTransition("ONLINE")).isFalse();
  }

  @Test
  void userPresenceStateSettersReplaceValues() {
    UserPresenceState state = new UserPresenceState();
    UUID userId = UUID.randomUUID();
    Instant timestamp = Instant.now();

    state.setUserId(userId);
    state.setPresence("OFFLINE");
    state.setLastEmittedAt(timestamp);
    state.setLastDerivedAt(timestamp);
    state.setConsecutiveSameStateCount(3);
    state.setUpdatedAt(timestamp);

    assertThat(state.getUserId()).isEqualTo(userId);
    assertThat(state.getPresence()).isEqualTo("OFFLINE");
    assertThat(state.getLastEmittedAt()).isEqualTo(timestamp);
    assertThat(state.getLastDerivedAt()).isEqualTo(timestamp);
    assertThat(state.getConsecutiveSameStateCount()).isEqualTo(3);
    assertThat(state.getUpdatedAt()).isEqualTo(timestamp);
  }

  @Test
  void presenceOutboxStartsUnpublished() {
    PresenceOutbox outbox = new PresenceOutbox("user.presence.v1", "{\"userId\":\"1\"}");

    assertThat(outbox.getEventType()).isEqualTo("user.presence.v1");
    assertThat(outbox.getPayload()).isEqualTo("{\"userId\":\"1\"}");
    assertThat(outbox.getRetryCount()).isZero();
    assertThat(outbox.getCreatedAt()).isNotNull();
    assertThat(outbox.getPublishedAt()).isNull();
  }

  @Test
  void presenceOutboxTracksPublishAndRetries() {
    PresenceOutbox outbox = new PresenceOutbox();
    Instant timestamp = Instant.now();

    outbox.setId(7L);
    outbox.setEventType("user.presence.v1");
    outbox.setPayload("{}");
    outbox.setCreatedAt(timestamp);
    outbox.setRetryCount(2);
    outbox.setLastError("previous failure");

    assertThat(outbox.getId()).isEqualTo(7L);
    assertThat(outbox.getEventType()).isEqualTo("user.presence.v1");
    assertThat(outbox.getPayload()).isEqualTo("{}");
    assertThat(outbox.getCreatedAt()).isEqualTo(timestamp);
    assertThat(outbox.getRetryCount()).isEqualTo(2);
    assertThat(outbox.getLastError()).isEqualTo("previous failure");

    outbox.incrementRetry("timeout");
    assertThat(outbox.getRetryCount()).isEqualTo(3);
    assertThat(outbox.getLastError()).isEqualTo("timeout");

    outbox.markPublished();
    assertThat(outbox.getPublishedAt()).isNotNull();
  }
}
