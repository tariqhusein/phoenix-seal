package io.phoenixseal.contracts.key;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Data;

@Data
@JsonPropertyOrder({"keyId", "publicKey", "signature"})
public class SignedPreKeyView {

    private Integer keyId;

    private String publicKey;

    private String signature;
}
