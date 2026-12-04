package io.phoenixseal.contracts.key;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonPropertyOrder({"keyId", "publicKey"})
public class OneTimePreKeyView {

    private Integer keyId;

    private String publicKey;

    public Integer getKeyId() {
        return keyId;
    }

    public void setKeyId(Integer keyId) {
        this.keyId = keyId;
    }

    public String getPublicKey() {
        return publicKey;
    }

    public void setPublicKey(String publicKey) {
        this.publicKey = publicKey;
    }
}
