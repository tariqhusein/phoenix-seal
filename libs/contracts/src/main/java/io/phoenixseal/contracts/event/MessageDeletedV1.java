package io.phoenixseal.contracts.event;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Data;

/** {@code message.deleted.v1} payload. Emitted once per retention-deleted message. */
@Data
@JsonPropertyOrder({"conversationId", "messageSeq", "deletedAt", "reason"})
public class MessageDeletedV1 {

  private String conversationId;

  private Long messageSeq;

  private String deletedAt;

  private String reason;
}
