package io.phoenixseal.key.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/** One device's identity keys: registration id, identity key, and signature scheme. */
@Entity
@Table(name = "device_keys")
@Data
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@NoArgsConstructor
public class DeviceKeys {

  @Id
  @EqualsAndHashCode.Include
  @Column(name = "device_id")
  private UUID deviceId;

  @Column(name = "user_id")
  private UUID userId;

  @Column(name = "registration_id")
  private Integer registrationId;

  @Column(name = "identity_key")
  private byte[] identityKey;

  @Column(name = "signature_scheme")
  private String signatureScheme;

  @Column(name = "created_at")
  private Instant createdAt;

  @Column(name = "updated_at")
  private Instant updatedAt;
}
