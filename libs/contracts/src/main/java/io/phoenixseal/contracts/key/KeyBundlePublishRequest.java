package io.phoenixseal.contracts.key;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * PUT /api/v1/users/{userId}/devices/{deviceId}/keys request (ADR-0002 &#167;2.8).
 * Public key material only.
 */
@JsonPropertyOrder({"registrationId", "identityKey", "signatureScheme", "signedPreKey", "oneTimePreKeys"})
public class KeyBundlePublishRequest {

    private Integer registrationId;

    private String identityKey;

    private String signatureScheme;

    private SignedPreKeyView signedPreKey;

    private List<OneTimePreKeyView> oneTimePreKeys;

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

    public List<OneTimePreKeyView> getOneTimePreKeys() {
        return oneTimePreKeys;
    }

    public void setOneTimePreKeys(List<OneTimePreKeyView> oneTimePreKeys) {
        this.oneTimePreKeys = oneTimePreKeys;
    }
}
