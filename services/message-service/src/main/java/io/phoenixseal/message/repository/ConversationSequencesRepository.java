package io.phoenixseal.message.repository;

import io.phoenixseal.message.domain.ConversationSequences;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for conversation sequence counters. */
public interface ConversationSequencesRepository
    extends JpaRepository<ConversationSequences, UUID> {

  /** Atomically increments and returns the conversation's last {@code seq}. */
  @Query(
      nativeQuery = true,
      value =
          """
          UPDATE conversation_sequences
             SET last_seq = last_seq + 1
           WHERE conversation_id = :conversationId
          RETURNING last_seq\
          """)
  Long incrementSeq(@Param("conversationId") UUID conversationId);
}
