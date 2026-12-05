package io.phoenixseal.contracts.key;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Data;

/** One public signed prekey: its {@code keyId}, base64 public key, and base64 signature. */
@Data
@JsonPropertyOrder({"keyId", "publicKey", "signature"})
public class SignedPreKeyView {

  private Integer keyId;

  private String publicKey;

  private String signature;
}
