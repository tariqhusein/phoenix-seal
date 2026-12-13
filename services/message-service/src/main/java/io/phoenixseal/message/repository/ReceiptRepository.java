package io.phoenixseal.message.repository;

import io.phoenixseal.message.domain.Receipt;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for device receipts. */
public interface ReceiptRepository extends JpaRepository<Receipt, UUID> {

  /**
   * Finds an existing receipt by the idempotency key.
   */
  Optional<Receipt> findByDeviceIdAndConversationIdAndMessageSeqAndClientMessageId(
      UUID deviceId,
      UUID conversationId,
      Long messageSeq,
      String clientMessageId);

  /**
   * Finds a receipt by device, conversation, and message sequence (ignoring clientMessageId).
   */
  Optional<Receipt> findByDeviceIdAndConversationIdAndMessageSeq(
      UUID deviceId,
      UUID conversationId,
      Long messageSeq);

  /**
   * Finds all receipts for a message in a conversation.
   */
  List<Receipt> findByConversationIdAndMessageSeq(
      UUID conversationId,
      Long messageSeq);

  /**
   * Finds all receipts for a message in a conversation grouped by user (requires joining with
   * device info). This is a simplified query - the service layer will enrich with user info.
   */
  @Query(
      "SELECT r FROM Receipt r "
          + "WHERE r.conversationId = :conversationId AND r.messageSeq = :messageSeq")
  List<Receipt> findByConversationAndSeq(
      @Param("conversationId") UUID conversationId,
      @Param("messageSeq") Long messageSeq);

  /**
   * Checks if any receipt exists for a message in a conversation.
   */
  boolean existsByConversationIdAndMessageSeq(UUID conversationId, Long messageSeq);
}
