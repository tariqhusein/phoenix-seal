package io.phoenixseal.contracts.key;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Data;

/** One public one-time prekey: its {@code keyId} and base64 public key. */
@Data
@JsonPropertyOrder({"keyId", "publicKey"})
public class OneTimePreKeyView {

  private Integer keyId;

  private String publicKey;
}
