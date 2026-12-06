package io.phoenixseal.message.domain;

import java.util.UUID;
import lombok.Data;

/** Composite identity of a {@link ConversationMemberRef}: conversation id plus user id. */
@Data
public class ConversationMemberRefId implements java.io.Serializable {

  private static final long serialVersionUID = 1L;

  private UUID conversationId;
  private UUID userId;
}
