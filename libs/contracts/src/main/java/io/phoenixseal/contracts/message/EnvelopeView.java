package io.phoenixseal.contracts.message;

import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.Data;

@Data
@JsonPropertyOrder({"recipientDeviceId", "ciphertext", "keyMetadata"})
public class EnvelopeView {

    private UUID recipientDeviceId;

    private String ciphertext;

    private JsonNode keyMetadata;
}
