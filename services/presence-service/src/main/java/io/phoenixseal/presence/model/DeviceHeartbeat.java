package io.phoenixseal.presence.model;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

/**
 * Represents a device heartbeat record. Each device can have at most one heartbeat record (upsert
 * semantics on device_id).
 */
@Table("device_heartbeat")
public class DeviceHeartbeat {

  @Id
  @Column("device_id")
  private UUID deviceId;

  @Column("user_id")
  private UUID userId;

  @Column("received_at")
  private Instant receivedAt;

  @Column("ttl_seconds")
  private int ttlSeconds;

  @Column("created_at")
  private Instant createdAt;

  @Column("updated_at")
  private Instant updatedAt;

  /** Creates an empty heartbeat for persistence mapping. */
  public DeviceHeartbeat() {}

  /**
   * Creates a heartbeat.
   *
   * @param deviceId the reporting device
   * @param userId the device owner
   * @param receivedAt when the heartbeat was received
   * @param ttlSeconds how long the heartbeat stays valid
   */
  public DeviceHeartbeat(UUID deviceId, UUID userId, Instant receivedAt, int ttlSeconds) {
    this.deviceId = deviceId;
    this.userId = userId;
    this.receivedAt = receivedAt;
    this.ttlSeconds = ttlSeconds;
    this.createdAt = Instant.now();
    this.updatedAt = Instant.now();
  }

  public UUID getDeviceId() {
    return deviceId;
  }

  public void setDeviceId(UUID deviceId) {
    this.deviceId = deviceId;
  }

  public UUID getUserId() {
    return userId;
  }

  public void setUserId(UUID userId) {
    this.userId = userId;
  }

  public Instant getReceivedAt() {
    return receivedAt;
  }

  public void setReceivedAt(Instant receivedAt) {
    this.receivedAt = receivedAt;
  }

  public int getTtlSeconds() {
    return ttlSeconds;
  }

  public void setTtlSeconds(int ttlSeconds) {
    this.ttlSeconds = ttlSeconds;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(Instant createdAt) {
    this.createdAt = createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  public void setUpdatedAt(Instant updatedAt) {
    this.updatedAt = updatedAt;
  }

  /** Checks if this heartbeat is still valid (not expired). */
  public boolean isValid(Instant now) {
    return receivedAt.plusSeconds(ttlSeconds).isAfter(now);
  }
}
