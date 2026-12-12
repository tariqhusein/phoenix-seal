package io.phoenixseal.conversation.repository;

import io.phoenixseal.conversation.entity.Membership;
import io.phoenixseal.conversation.entity.Conversation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Repository for Membership entity.
 */
@Repository
public interface MembershipRepository extends JpaRepository<Membership, UUID> {

  /**
   * Find membership by conversation and user.
   */
  Optional<Membership> findByConversationAndUserId(Conversation conversation, UUID userId);

  /**
   * Find all memberships for a conversation.
   */
  List<Membership> findByConversation(Conversation conversation);

  /**
   * Find all memberships for a conversation with role ADMIN.
   */
  List<Membership> findByConversationAndRole(Conversation conversation, Membership.Role role);

  /**
   * Count memberships for a conversation.
   */
  long countByConversation(Conversation conversation);

  /**
   * Delete membership by conversation and user.
   */
  @Modifying
  @Transactional
  @Query("DELETE FROM Membership m WHERE m.conversation = :conversation AND m.userId = :userId")
  void deleteByConversationAndUserId(@Param("conversation") Conversation conversation, @Param("userId") UUID userId);

  /**
   * Find oldest member (by joinedAt) in a conversation excluding a specific user.
   */
  @Query("""
      SELECT m FROM Membership m
      WHERE m.conversation = :conversation AND m.userId != :excludeUserId
      ORDER BY m.joinedAt ASC
      """)
  List<Membership> findOldestMembersExcluding(@Param("conversation") Conversation conversation, @Param("excludeUserId") UUID excludeUserId);

  /**
   * Check if a user is an admin in a conversation.
   */
  @Query("""
      SELECT CASE WHEN COUNT(m) > 0 THEN true ELSE false END
      FROM Membership m
      WHERE m.conversation = :conversation AND m.userId = :userId AND m.role = io.phoenixseal.conversation.entity.Membership.Role.ADMIN
      """)
  boolean isAdmin(@Param("conversation") Conversation conversation, @Param("userId") UUID userId);

  /**
   * Check if a user is a participant in a conversation.
   */
  @Query("""
      SELECT CASE WHEN COUNT(m) > 0 THEN true ELSE false END
      FROM Membership m
      WHERE m.conversation = :conversation AND m.userId = :userId
      """)
  boolean isParticipant(@Param("conversation") Conversation conversation, @Param("userId") UUID userId);
}