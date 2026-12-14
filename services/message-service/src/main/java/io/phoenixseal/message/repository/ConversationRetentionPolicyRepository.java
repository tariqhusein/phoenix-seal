package io.phoenixseal.message.repository;

import io.phoenixseal.message.domain.ConversationRetentionPolicy;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for local retention policy projection rows. */
public interface ConversationRetentionPolicyRepository
    extends JpaRepository<ConversationRetentionPolicy, UUID> {

  /** Returns the projected policy for a conversation, if any event has been seen. */
  Optional<ConversationRetentionPolicy> findById(UUID conversationId);
}
