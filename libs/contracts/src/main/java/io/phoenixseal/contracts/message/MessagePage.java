package io.phoenixseal.contracts.message;

import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Data;

/**
 * GET /api/v1/conversations/{conversationId}/messages response (ADR-0002 &#167;5).
 */
@Data
@JsonPropertyOrder({"conversationId", "messages", "hasMore", "nextBeforeSeq", "nextAfterSeq"})
public class MessagePage {

    private UUID conversationId;

    private List<MessageView> messages;

    private boolean hasMore;

    private Long nextBeforeSeq;

    private Long nextAfterSeq;
}
