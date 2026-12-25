package io.phoenixseal.contracts.event;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Data;

/**
 * {@code message.deleted.v1} payload. Emitted once per retention-deleted message.
 *
 * <p>When the deleted message referenced a media attachment, {@code mediaId} carries that
 * reference so the Media Service can remove the blob and its metadata row (deletion linkage,
 * story 4.2 Option A). The field is additive and optional: events without it behave as before.
 */
@Data
@JsonPropertyOrder({"conversationId", "messageSeq", "deletedAt", "reason", "mediaId"})
public class MessageDeletedV1 {

  private String conversationId;

  private Long messageSeq;

  private String deletedAt;

  private String reason;

  /** Optional mediaId when the deleted message referenced a registered media attachment. */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  private String mediaId;
}
