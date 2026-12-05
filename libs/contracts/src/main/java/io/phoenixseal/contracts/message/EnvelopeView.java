package io.phoenixseal.contracts.message;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.UUID;
import lombok.Data;

/**
 * One recipient device's envelope as returned in a history page; {@code keyMetadata} stays opaque
 * to the server beyond {@code scheme} (ADR-0002 &#167;5).
 */
@Data
@JsonPropertyOrder({"recipientDeviceId", "ciphertext", "keyMetadata"})
public class EnvelopeView {

  private UUID recipientDeviceId;

  private String ciphertext;

  private JsonNode keyMetadata;
}
