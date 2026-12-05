package io.phoenixseal.contracts.key;

import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Data;

@Data
@JsonPropertyOrder({"deviceId", "registrationId", "identityKey", "signatureScheme", "signedPreKey",
    "oneTimePreKey"})
public class DeviceKeyBundle {

    private UUID deviceId;

    private Integer registrationId;

    private String identityKey;

    private String signatureScheme;

    private SignedPreKeyView signedPreKey;

    private OneTimePreKeyView oneTimePreKey;
}
