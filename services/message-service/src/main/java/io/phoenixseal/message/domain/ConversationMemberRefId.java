package io.phoenixseal.message.domain;

import java.util.UUID;

import lombok.Data;

@Data
public class ConversationMemberRefId implements java.io.Serializable {

    private static final long serialVersionUID = 1L;

    private UUID conversationId;
    private UUID userId;
}
