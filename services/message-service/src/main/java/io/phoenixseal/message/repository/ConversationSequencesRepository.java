package io.phoenixseal.message.repository;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import io.phoenixseal.message.domain.ConversationSequences;

public interface ConversationSequencesRepository extends JpaRepository<ConversationSequences, UUID> {

    @Query(nativeQuery = true, value = """
        UPDATE conversation_sequences
           SET last_seq = last_seq + 1
         WHERE conversation_id = :conversationId
        RETURNING last_seq""")
    Long incrementSeq(@Param("conversationId") UUID conversationId);
}
