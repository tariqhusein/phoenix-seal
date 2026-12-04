package io.phoenixseal.key.domain;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

public class OneTimePreKeyId implements Serializable {

    private static final long serialVersionUID = 1L;

    private UUID deviceId;
    private Integer keyId;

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

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof OneTimePreKeyId that)) return false;
        return Objects.equals(deviceId, that.deviceId) && Objects.equals(keyId, that.keyId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(deviceId, keyId);
    }
}
