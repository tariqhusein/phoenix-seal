package io.phoenixseal.contracts.message;

import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.databind.JsonNode;

@JsonPropertyOrder({"recipientDeviceId", "ciphertext", "keyMetadata"})
public class EnvelopeView {

    private UUID recipientDeviceId;

    private String ciphertext;

    private JsonNode keyMetadata;

    public UUID getRecipientDeviceId() {
        return recipientDeviceId;
    }

    public void setRecipientDeviceId(UUID recipientDeviceId) {
        this.recipientDeviceId = recipientDeviceId;
    }

    public String getCiphertext() {
        return ciphertext;
    }

    public void setCiphertext(String ciphertext) {
        this.ciphertext = ciphertext;
    }

    public JsonNode getKeyMetadata() {
        return keyMetadata;
    }

    public void setKeyMetadata(JsonNode keyMetadata) {
        this.keyMetadata = keyMetadata;
    }
}
