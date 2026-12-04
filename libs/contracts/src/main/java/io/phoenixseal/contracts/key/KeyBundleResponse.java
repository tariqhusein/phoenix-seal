package io.phoenixseal.contracts.key;

import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * GET /api/v1/users/{userId}/keys response (ADR-0002 &#167;2.9).
 */
@JsonPropertyOrder({"userId", "devices"})
public class KeyBundleResponse {

    private UUID userId;

    private List<DeviceKeyBundle> devices;

    public UUID getUserId() {
        return userId;
    }

    public void setUserId(UUID userId) {
        this.userId = userId;
    }

    public List<DeviceKeyBundle> getDevices() {
        return devices;
    }

    public void setDevices(List<DeviceKeyBundle> devices) {
        this.devices = devices;
    }
}
