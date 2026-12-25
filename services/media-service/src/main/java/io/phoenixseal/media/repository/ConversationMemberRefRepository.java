package io.phoenixseal.media.repository;

import io.phoenixseal.media.domain.ConversationMemberRef;
import io.phoenixseal.media.domain.ConversationMemberRefId;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for local conversation membership rows. */
public interface ConversationMemberRefRepository
    extends JpaRepository<ConversationMemberRef, ConversationMemberRefId> {

  /** Returns whether the user is a member of the conversation. */
  boolean existsByConversationIdAndUserId(UUID conversationId, UUID userId);
}
