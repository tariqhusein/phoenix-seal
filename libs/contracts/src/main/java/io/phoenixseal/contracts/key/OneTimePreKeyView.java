package io.phoenixseal.contracts.key;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Data;

@Data
@JsonPropertyOrder({"keyId", "publicKey"})
public class OneTimePreKeyView {

    private Integer keyId;

    private String publicKey;
}
