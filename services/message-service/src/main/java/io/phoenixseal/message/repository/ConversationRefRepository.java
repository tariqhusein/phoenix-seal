package io.phoenixseal.message.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import io.phoenixseal.message.domain.ConversationRef;

public interface ConversationRefRepository extends JpaRepository<ConversationRef, UUID> {

    Optional<ConversationRef> findById(UUID conversationId);
}
