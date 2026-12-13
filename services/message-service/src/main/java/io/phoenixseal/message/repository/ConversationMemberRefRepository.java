package io.phoenixseal.message.repository;

import io.phoenixseal.message.domain.ConversationMemberRef;
import io.phoenixseal.message.domain.ConversationMemberRefId;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/** Repository for local conversation membership rows. */
public interface ConversationMemberRefRepository
    extends JpaRepository<ConversationMemberRef, ConversationMemberRefId> {

  /** Returns whether the user is a member of the conversation. */
  boolean existsByConversationIdAndUserId(UUID conversationId, UUID userId);

  /** Returns all user IDs that are members of the conversation. */
  @Query(
      "SELECT cmr.id.userId FROM ConversationMemberRef cmr "
          + "WHERE cmr.id.conversationId = :conversationId")
  List<UUID> findUserIdsByConversationId(UUID conversationId);
}
