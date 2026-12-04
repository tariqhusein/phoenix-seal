package io.phoenixseal.contracts.key;

import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * One device's public bundle as returned by GET /api/v1/users/{userId}/keys (ADR-0002 &#167;2.9).
 */
@JsonPropertyOrder({"deviceId", "registrationId", "identityKey", "signatureScheme", "signedPreKey", "oneTimePreKey"})
public class DeviceKeyBundle {

    private UUID deviceId;

    private Integer registrationId;

    private String identityKey;

    private String signatureScheme;

    private SignedPreKeyView signedPreKey;

    private OneTimePreKeyView oneTimePreKey;

    public UUID getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(UUID deviceId) {
        this.deviceId = deviceId;
    }

    public Integer getRegistrationId() {
        return registrationId;
    }

    public void setRegistrationId(Integer registrationId) {
        this.registrationId = registrationId;
    }

    public String getIdentityKey() {
        return identityKey;
    }

    public void setIdentityKey(String identityKey) {
        this.identityKey = identityKey;
    }

    public String getSignatureScheme() {
        return signatureScheme;
    }

    public void setSignatureScheme(String signatureScheme) {
        this.signatureScheme = signatureScheme;
    }

    public SignedPreKeyView getSignedPreKey() {
        return signedPreKey;
    }

    public void setSignedPreKey(SignedPreKeyView signedPreKey) {
        this.signedPreKey = signedPreKey;
    }

    public OneTimePreKeyView getOneTimePreKey() {
        return oneTimePreKey;
    }

    public void setOneTimePreKey(OneTimePreKeyView oneTimePreKey) {
        this.oneTimePreKey = oneTimePreKey;
    }
}
