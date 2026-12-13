package io.phoenixseal.user.model;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

/** Device entity. */
@Table("devices")
public class Device {

  @Id
  @Column("device_id")
  private UUID deviceId;

  @Column("user_id")
  private UUID userId;

  @Column("device_name")
  private String deviceName;

  @Column("platform")
  private String platform;

  @Column("push_token")
  private String pushToken;

  @Column("public_key")
  private byte[] publicKey;

  @Column("created_at")
  private Instant createdAt;

  @Column("updated_at")
  private Instant updatedAt;

  @Column("last_seen_at")
  private Instant lastSeenAt;

  /** Creates an empty device for persistence mapping. */
  public Device() {}

  /**
   * Creates a device.
   *
   * @param deviceId the device identifier
   * @param userId the owning user
   * @param deviceName human readable device name
   * @param platform device platform
   */
  public Device(UUID deviceId, UUID userId, String deviceName, String platform) {
    this.deviceId = deviceId;
    this.userId = userId;
    this.deviceName = deviceName;
    this.platform = platform;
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

  public String getDeviceName() {
    return deviceName;
  }

  public void setDeviceName(String deviceName) {
    this.deviceName = deviceName;
  }

  public String getPlatform() {
    return platform;
  }

  public void setPlatform(String platform) {
    this.platform = platform;
  }

  public String getPushToken() {
    return pushToken;
  }

  public void setPushToken(String pushToken) {
    this.pushToken = pushToken;
  }

  public byte[] getPublicKey() {
    return publicKey;
  }

  public void setPublicKey(byte[] publicKey) {
    this.publicKey = publicKey;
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

  public Instant getLastSeenAt() {
    return lastSeenAt;
  }

  public void setLastSeenAt(Instant lastSeenAt) {
    this.lastSeenAt = lastSeenAt;
  }
}
