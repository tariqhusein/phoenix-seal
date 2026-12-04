package io.phoenixseal.message.repository;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import io.phoenixseal.message.domain.ConversationMemberRef;
import io.phoenixseal.message.domain.ConversationMemberRefId;

public interface ConversationMemberRefRepository extends JpaRepository<ConversationMemberRef, ConversationMemberRefId> {

    boolean existsByConversationIdAndUserId(UUID conversationId, UUID userId);
}
