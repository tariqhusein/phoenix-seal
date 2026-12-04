package io.phoenixseal.contracts.message;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * One ciphertext envelope addressed to a single recipient device.
 * {@code keyMetadata} is opaque to the server except for {@code scheme}.
 */
@JsonPropertyOrder({"recipientDeviceId", "ciphertext", "keyMetadata"})
public class Envelope {

    @NotNull
    private UUID recipientDeviceId;

    @NotNull
    private String ciphertext;

    @NotNull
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
