package io.phoenixseal.conversation.repository;

import io.phoenixseal.conversation.entity.Conversation;
import io.phoenixseal.conversation.entity.RecordRequest;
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
 * Repository for RecordRequest entity.
 */
@Repository
public interface RecordRequestRepository extends JpaRepository<RecordRequest, UUID> {

  /**
   * Find record request by conversation and requester.
   */
  Optional<RecordRequest> findByConversationAndRequesterId(Conversation conversation, UUID requesterId);

  /**
   * Find pending or approved record requests for a conversation.
   */
  List<RecordRequest> findByConversationAndStatusIn(Conversation conversation, List<RecordRequest.Status> statuses);

  /**
   * Find all record requests for a conversation.
   */
  List<RecordRequest> findByConversation(Conversation conversation);

  /**
   * Check if there's an existing REQUESTED or APPROVED request for a conversation by a requester.
   */
  @Query("""
      SELECT CASE WHEN COUNT(r) > 0 THEN true ELSE false END
      FROM RecordRequest r
      WHERE r.conversation = :conversation AND r.requesterId = :requesterId
      AND r.status IN (io.phoenixseal.conversation.entity.RecordRequest.Status.REQUESTED, io.phoenixseal.conversation.entity.RecordRequest.Status.APPROVED)
      """)
  boolean existsPendingOrApprovedByRequester(@Param("conversation") Conversation conversation, @Param("requesterId") UUID requesterId);

  /**
   * Count approved requests for a conversation (excluding the requester).
   */
  @Query("""
      SELECT COUNT(r) FROM RecordRequest r
      WHERE r.conversation = :conversation AND r.status = io.phoenixseal.conversation.entity.RecordRequest.Status.APPROVED
      """)
  long countApprovedByConversation(@Param("conversation") Conversation conversation);

  /**
   * Count all other participants who need to approve (total participants - 1 requester).
   */
  @Query("""
      SELECT COUNT(m) FROM Membership m
      WHERE m.conversation = :conversation AND m.userId != :requesterId
      """)
  long countOtherParticipants(@Param("conversation") Conversation conversation, @Param("requesterId") UUID requesterId);

  /**
   * Update status of a record request.
   */
  @Modifying
  @Transactional
  @Query("""
      UPDATE RecordRequest r
      SET r.status = :status, r.resolvedAt = :resolvedAt
      WHERE r.id = :id
      """)
  void updateStatus(@Param("id") UUID id, @Param("status") RecordRequest.Status status, @Param("resolvedAt") java.time.OffsetDateTime resolvedAt);

  /**
   * Revoke all open requests for a conversation.
   */
  @Modifying
  @Transactional
  @Query("""
      UPDATE RecordRequest r
      SET r.status = io.phoenixseal.conversation.entity.RecordRequest.Status.REVOKED, r.resolvedAt = :resolvedAt
      WHERE r.conversation = :conversation AND r.status IN (io.phoenixseal.conversation.entity.RecordRequest.Status.REQUESTED, io.phoenixseal.conversation.entity.RecordRequest.Status.APPROVED)
      """)
  void revokeOpenRequests(@Param("conversation") Conversation conversation, @Param("resolvedAt") java.time.OffsetDateTime resolvedAt);
}