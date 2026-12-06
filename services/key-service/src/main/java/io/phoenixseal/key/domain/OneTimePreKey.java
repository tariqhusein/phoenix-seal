package io.phoenixseal.key.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/** A public one-time prekey for a device, marked used once it has been handed out. */
@Entity
@Table(name = "one_time_prekeys")
@IdClass(OneTimePreKeyId.class)
@Data
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@NoArgsConstructor
public class OneTimePreKey {

  @Id
  @EqualsAndHashCode.Include
  @Column(name = "device_id")
  private UUID deviceId;

  @Id
  @EqualsAndHashCode.Include
  @Column(name = "key_id")
  private Integer keyId;

  @Column(name = "public_key")
  private byte[] publicKey;

  @Column(name = "used_at")
  private Instant usedAt;
}
