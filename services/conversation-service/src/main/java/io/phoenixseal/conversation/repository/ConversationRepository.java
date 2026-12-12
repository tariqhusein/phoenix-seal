package io.phoenixseal.conversation.repository;

import io.phoenixseal.conversation.entity.Conversation;
import io.phoenixseal.conversation.entity.Membership;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Repository for Conversation entity.
 */
@Repository
public interface ConversationRepository extends JpaRepository<Conversation, UUID> {

  /**
   * Find conversations where the user is a participant, ordered by updatedAt desc.
   */
  @Query("""
      SELECT DISTINCT c FROM Conversation c
      JOIN c.memberships m
      WHERE m.userId = :userId
      ORDER BY c.updatedAt DESC
      """)
  Page<Conversation> findByParticipantUserId(@Param("userId") UUID userId, Pageable pageable);

  /**
   * Find conversations where the user is a participant, with cursor-based pagination.
   */
  @Query("""
      SELECT DISTINCT c FROM Conversation c
      JOIN c.memberships m
      WHERE m.userId = :userId
      AND (:afterSeq IS NULL OR c.updatedAt < :afterSeq)
      AND (:beforeSeq IS NULL OR c.updatedAt > :beforeSeq)
      ORDER BY c.updatedAt DESC
      """)
  List<Conversation> findByParticipantUserIdWithCursor(
      @Param("userId") UUID userId,
      @Param("afterSeq") OffsetDateTime afterSeq,
      @Param("beforeSeq") OffsetDateTime beforeSeq,
      Pageable pageable
  );

  /**
   * Check if a user is a participant in a conversation.
   */
  @Query("""
      SELECT CASE WHEN COUNT(m) > 0 THEN true ELSE false END
      FROM Membership m
      WHERE m.conversation.id = :conversationId AND m.userId = :userId
      """)
  boolean existsByConversationIdAndUserId(@Param("conversationId") UUID conversationId, @Param("userId") UUID userId);

  /**
   * Find conversation with memberships eagerly loaded.
   */
  @Query("""
      SELECT c FROM Conversation c
      LEFT JOIN FETCH c.memberships m
      WHERE c.id = :id
      """)
  Optional<Conversation> findWithMembershipsById(@Param("id") UUID id);

  /**
   * Count participants in a conversation.
   */
  @Query("""
      SELECT COUNT(m) FROM Membership m WHERE m.conversation.id = :conversationId
      """)
  long countParticipantsByConversationId(@Param("conversationId") UUID conversationId);

  /**
   * Find admins of a conversation.
   */
  @Query("""
      SELECT m FROM Membership m
      WHERE m.conversation.id = :conversationId AND m.role = io.phoenixseal.conversation.entity.Membership.Role.ADMIN
      ORDER BY m.joinedAt ASC
      """)
  List<Membership> findAdminsByConversationId(@Param("conversationId") UUID conversationId);

  /**
   * Find oldest member (by joinedAt) in a conversation.
   */
  @Query("""
      SELECT m FROM Membership m
      WHERE m.conversation.id = :conversationId
      ORDER BY m.joinedAt ASC
      """)
  List<Membership> findMembersOrderedByJoinedAt(@Param("conversationId") UUID conversationId);

  /**
   * Find membership by conversation and user.
   */
  @Query("""
      SELECT m FROM Membership m
      WHERE m.conversation.id = :conversationId AND m.userId = :userId
      """)
  Optional<Membership> findByConversationIdAndUserId(@Param("conversationId") UUID conversationId, @Param("userId") UUID userId);
}