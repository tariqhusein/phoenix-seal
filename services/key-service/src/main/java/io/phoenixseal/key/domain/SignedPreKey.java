package io.phoenixseal.key.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "signed_prekeys")
@IdClass(SignedPreKeyId.class)
@Data
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@NoArgsConstructor
public class SignedPreKey {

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

    @Column(name = "signature")
    private byte[] signature;

    @Column(name = "created_at")
    private Instant createdAt;
}
