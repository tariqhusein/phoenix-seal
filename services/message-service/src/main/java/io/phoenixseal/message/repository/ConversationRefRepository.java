package io.phoenixseal.message.repository;

import io.phoenixseal.message.domain.ConversationRef;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for local conversation rows. */
public interface ConversationRefRepository extends JpaRepository<ConversationRef, UUID> {

  /** Returns the local conversation record, if this service has seen it. */
  Optional<ConversationRef> findById(UUID conversationId);
}
