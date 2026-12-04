package io.phoenixseal.contracts.message;

import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * One message within a history page. {@code envelope} is the caller device's entry only (ADR-0002 &#167;5).
 */
@JsonPropertyOrder({"messageId", "seq", "senderUserId", "senderDeviceId", "clientMessageId", "contentType", "createdAt", "envelope"})
public class MessageView {

    private UUID messageId;

    private Long seq;

    private UUID senderUserId;

    private UUID senderDeviceId;

    private String clientMessageId;

    private String contentType;

    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
    private String createdAt;

    private EnvelopeView envelope;

    public UUID getMessageId() {
        return messageId;
    }

    public void setMessageId(UUID messageId) {
        this.messageId = messageId;
    }

    public Long getSeq() {
        return seq;
    }

    public void setSeq(Long seq) {
        this.seq = seq;
    }

    public UUID getSenderUserId() {
        return senderUserId;
    }

    public void setSenderUserId(UUID senderUserId) {
        this.senderUserId = senderUserId;
    }

    public UUID getSenderDeviceId() {
        return senderDeviceId;
    }

    public void setSenderDeviceId(UUID senderDeviceId) {
        this.senderDeviceId = senderDeviceId;
    }

    public String getClientMessageId() {
        return clientMessageId;
    }

    public void setClientMessageId(String clientMessageId) {
        this.clientMessageId = clientMessageId;
    }

    public String getContentType() {
        return contentType;
    }

    public void setContentType(String contentType) {
        this.contentType = contentType;
    }

    public String getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(String createdAt) {
        this.createdAt = createdAt;
    }

    public EnvelopeView getEnvelope() {
        return envelope;
    }

    public void setEnvelope(EnvelopeView envelope) {
        this.envelope = envelope;
    }
}
