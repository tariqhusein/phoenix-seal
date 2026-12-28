package io.phoenixseal.message.repository;

import io.phoenixseal.message.domain.ConversationSequences;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for conversation sequence counters. */
public interface ConversationSequencesRepository
    extends JpaRepository<ConversationSequences, UUID> {

  /**
   * Atomically increments and returns the conversation's last {@code seq}. Creates the counter
   * row on first send (Kafka-projected conversations have no pre-seeded row), so the first
   * message allocates seq 1.
   */
  @Query(
      nativeQuery = true,
      value =
          """
          INSERT INTO conversation_sequences (conversation_id, last_seq)
          VALUES (:conversationId, 1)
          ON CONFLICT (conversation_id)
          DO UPDATE SET last_seq = conversation_sequences.last_seq + 1
          RETURNING last_seq\
          """)
  Long incrementSeq(@Param("conversationId") UUID conversationId);
}
