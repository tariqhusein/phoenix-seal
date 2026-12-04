package io.phoenixseal.key.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import jakarta.persistence.Id;

@Entity
@Table(name = "one_time_prekeys")
@IdClass(OneTimePreKeyId.class)
public class OneTimePreKey {

    @Id
    @Column(name = "device_id")
    private UUID deviceId;

    @Id
    @Column(name = "key_id")
    private Integer keyId;

    @Column(name = "public_key")
    private byte[] publicKey;

    @Column(name = "used_at")
    private Instant usedAt;

    public UUID getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(UUID deviceId) {
        this.deviceId = deviceId;
    }

    public Integer getKeyId() {
        return keyId;
    }

    public void setKeyId(Integer keyId) {
        this.keyId = keyId;
    }

    public byte[] getPublicKey() {
        return publicKey;
    }

    public void setPublicKey(byte[] publicKey) {
        this.publicKey = publicKey;
    }

    public Instant getUsedAt() {
        return usedAt;
    }

    public void setUsedAt(Instant usedAt) {
        this.usedAt = usedAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof OneTimePreKey that)) return false;
        return Objects.equals(deviceId, that.deviceId) && Objects.equals(keyId, that.keyId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(deviceId, keyId);
    }
}
