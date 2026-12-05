package io.phoenixseal.contracts.message;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import jakarta.validation.constraints.NotNull;
import java.util.Map;
import java.util.UUID;
import lombok.Data;

/**
 * One ciphertext envelope addressed to a single recipient device. {@code keyMetadata} is opaque to
 * the server except for {@code scheme}.
 */
@Data
@JsonPropertyOrder({"recipientDeviceId", "ciphertext", "keyMetadata"})
public class Envelope {

  @NotNull private UUID recipientDeviceId;

  @NotNull private String ciphertext;

  @NotNull private Map<String, Object> keyMetadata;
}
