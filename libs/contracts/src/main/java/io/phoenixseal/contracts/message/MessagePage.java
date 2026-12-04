package io.phoenixseal.contracts.message;

import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * GET /api/v1/conversations/{conversationId}/messages response (ADR-0002 &#167;5).
 */
@JsonPropertyOrder({"conversationId", "messages", "hasMore", "nextBeforeSeq", "nextAfterSeq"})
public class MessagePage {

    private UUID conversationId;

    private List<MessageView> messages;

    private boolean hasMore;

    private Long nextBeforeSeq;

    private Long nextAfterSeq;

    public UUID getConversationId() {
        return conversationId;
    }

    public void setConversationId(UUID conversationId) {
        this.conversationId = conversationId;
    }

    public List<MessageView> getMessages() {
        return messages;
    }

    public void setMessages(List<MessageView> messages) {
        this.messages = messages;
    }

    public boolean isHasMore() {
        return hasMore;
    }

    public void setHasMore(boolean hasMore) {
        this.hasMore = hasMore;
    }

    public Long getNextBeforeSeq() {
        return nextBeforeSeq;
    }

    public void setNextBeforeSeq(Long nextBeforeSeq) {
        this.nextBeforeSeq = nextBeforeSeq;
    }

    public Long getNextAfterSeq() {
        return nextAfterSeq;
    }

    public void setNextAfterSeq(Long nextAfterSeq) {
        this.nextAfterSeq = nextAfterSeq;
    }
}
