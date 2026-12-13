package io.phoenixseal.message.repository;

import io.phoenixseal.message.domain.Message;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository for stored message rows. */
public interface MessageRepository extends JpaRepository<Message, UUID> {

  /** Returns the message already stored under an idempotency key, if any. */
  Optional<Message> findBySenderDeviceIdAndClientMessageId(
      UUID senderDeviceId, String clientMessageId);

  /** Returns the message for a conversation and sequence number. */
  Optional<Message> findByConversationIdAndSeq(UUID conversationId, Long seq);

  /** Checks if a message exists for a conversation and sequence. */
  boolean existsByConversationIdAndSeq(UUID conversationId, Long seq);
}
