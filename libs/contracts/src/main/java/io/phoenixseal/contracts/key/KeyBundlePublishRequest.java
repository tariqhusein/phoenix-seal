package io.phoenixseal.contracts.key;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Data;

/**
 * PUT /api/v1/users/{userId}/devices/{deviceId}/keys request (ADR-0002 &#167;2.8). Public key
 * material only.
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = false)
@JsonPropertyOrder({
  "registrationId",
  "identityKey",
  "signatureScheme",
  "signedPreKey",
  "oneTimePreKeys"
})
public class KeyBundlePublishRequest {

  private Integer registrationId;

  private String identityKey;

  private String signatureScheme;

  private SignedPreKeyView signedPreKey;

  private java.util.List<OneTimePreKeyView> oneTimePreKeys;
}
