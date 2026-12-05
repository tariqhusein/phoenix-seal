package io.phoenixseal.key.domain;

import java.util.UUID;

import lombok.Data;

@Data
public class SignedPreKeyId implements java.io.Serializable {

    private static final long serialVersionUID = 1L;

    private UUID deviceId;
    private Integer keyId;
}
