package io.phoenixseal.message.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.UUID;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

/** Device receipt for a message in a conversation. */
@Entity
@Table(
    name = "receipts",
    uniqueConstraints = {
        @UniqueConstraint(
            name = "uk_receipt_device_conversation_seq",
            columnNames = {"device_id", "conversation_id", "message_seq"}),
        @UniqueConstraint(
            name = "uk_receipt_idempotency",
            columnNames = {"device_id", "conversation_id", "message_seq", "client_message_id"})
    })
@Getter
@Setter
@ToString
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@NoArgsConstructor
public class Receipt {

  @Id
  @EqualsAndHashCode.Include
  @Column(name = "id")
  private UUID id;

  @Column(name = "device_id", nullable = false)
  private UUID deviceId;

  @Column(name = "conversation_id", nullable = false)
  private UUID conversationId;

  @Column(name = "message_seq", nullable = false)
  private Long messageSeq;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false)
  @JdbcTypeCode(SqlTypes.NAMED_ENUM)
  private ReceiptStatus status = ReceiptStatus.PENDING;

  @Column(name = "client_message_id", nullable = false)
  private String clientMessageId;

  @CreationTimestamp
  @Column(name = "received_at", nullable = false, updatable = false)
  private Instant receivedAt;

  @UpdateTimestamp
  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  /** Receipt status hierarchy: PENDING < DELIVERED < READ. */
  public enum ReceiptStatus {
    PENDING,
    DELIVERED,
    READ
  }
}
