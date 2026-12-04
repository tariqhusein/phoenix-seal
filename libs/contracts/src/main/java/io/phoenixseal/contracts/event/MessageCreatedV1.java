package io.phoenixseal.contracts.event;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * {@code message.created.v1} payload (ADR-0002 &#167;8.3). No ciphertext or keyMetadata.
 */
@JsonPropertyOrder({"messageId", "seq", "senderUserId", "senderDeviceId", "clientMessageId", "contentType", "createdAt", "recipientDeviceIds"})
public class MessageCreatedV1 {

    private String messageId;

    private Long seq;

    private String senderUserId;

    private String senderDeviceId;

    private String clientMessageId;

    private String contentType;

    private String createdAt;

    private List<String> recipientDeviceIds;

    public String getMessageId() {
        return messageId;
    }

    public void setMessageId(String messageId) {
        this.messageId = messageId;
    }

    public Long getSeq() {
        return seq;
    }

    public void setSeq(Long seq) {
        this.seq = seq;
    }

    public String getSenderUserId() {
        return senderUserId;
    }

    public void setSenderUserId(String senderUserId) {
        this.senderUserId = senderUserId;
    }

    public String getSenderDeviceId() {
        return senderDeviceId;
    }

    public void setSenderDeviceId(String senderDeviceId) {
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

    public List<String> getRecipientDeviceIds() {
        return recipientDeviceIds;
    }

    public void setRecipientDeviceIds(List<String> recipientDeviceIds) {
        this.recipientDeviceIds = recipientDeviceIds;
    }
}
