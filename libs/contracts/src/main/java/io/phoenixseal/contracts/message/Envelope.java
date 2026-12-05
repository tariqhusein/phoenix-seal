package io.phoenixseal.contracts.message;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.Data;

/**
 * One ciphertext envelope addressed to a single recipient device.
 * {@code keyMetadata} is opaque to the server except for {@code scheme}.
 */
@Data
@JsonPropertyOrder({"recipientDeviceId", "ciphertext", "keyMetadata"})
public class Envelope {

    @NotNull
    private UUID recipientDeviceId;

    @NotNull
    private String ciphertext;

    @NotNull
    private JsonNode keyMetadata;
}
