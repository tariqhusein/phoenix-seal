package io.phoenixseal.contracts.key;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.util.List;
import java.util.UUID;
import lombok.Data;

/** GET /api/v1/users/{userId}/keys response (ADR-0002 &#167;2.9). */
@Data
@JsonPropertyOrder({"userId", "devices"})
public class KeyBundleResponse {

  private UUID userId;

  private List<DeviceKeyBundle> devices;
}
