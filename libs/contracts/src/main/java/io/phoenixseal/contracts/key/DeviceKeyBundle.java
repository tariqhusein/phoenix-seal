package io.phoenixseal.contracts.key;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.util.UUID;
import lombok.Data;

/**
 * One device's public key bundle: registration id, identity key, signed prekey, and at most one
 * remaining one-time prekey (ADR-0002 &#167;2.9).
 */
@Data
@JsonPropertyOrder({
  "deviceId",
  "registrationId",
  "identityKey",
  "signatureScheme",
  "signedPreKey",
  "oneTimePreKey"
})
public class DeviceKeyBundle {

  private UUID deviceId;

  private Integer registrationId;

  private String identityKey;

  private String signatureScheme;

  private SignedPreKeyView signedPreKey;

  private OneTimePreKeyView oneTimePreKey;
}
