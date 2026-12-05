package io.phoenixseal.contracts.event;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Data;

/**
 * {@code message.created.v1} payload (ADR-0002 &#167;8.3). No ciphertext or keyMetadata.
 */
@Data
@JsonPropertyOrder({"messageId", "seq", "senderUserId", "senderDeviceId", "clientMessageId",
    "contentType", "createdAt", "recipientDeviceIds"})
public class MessageCreatedV1 {

    private String messageId;

    private Long seq;

    private String senderUserId;

    private String senderDeviceId;

    private String clientMessageId;

    private String contentType;

    private String createdAt;

    private List<String> recipientDeviceIds;
}
