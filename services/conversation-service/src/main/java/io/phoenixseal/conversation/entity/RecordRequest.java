package io.phoenixseal.conversation.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Record request entity for retention exemption requests.
 */
@Entity
@Table(
    name = "record_request",
    uniqueConstraints = @UniqueConstraint(
        name = "uk_record_request_conversation_requester",
        columnNames = {"conversation_id", "requester_id"}
    )
)
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RecordRequest {

  @Id
  @Column(name = "id", nullable = false, updatable = false)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "conversation_id", nullable = false)
  @JsonIgnore
  private Conversation conversation;

  @Column(name = "requester_id", nullable = false)
  private UUID requesterId;

  @Column(name = "status", nullable = false, length = 20)
  @Enumerated(EnumType.STRING)
  private Status status;

  @Column(name = "created_at", nullable = false)
  private OffsetDateTime createdAt;

  @Column(name = "resolved_at")
  private OffsetDateTime resolvedAt;

  @PrePersist
  void onCreate() {
    if (id == null) {
      id = UUID.randomUUID();
    }
    if (createdAt == null) {
      createdAt = OffsetDateTime.now();
    }
    if (status == null) {
      status = Status.REQUESTED;
    }
  }

  /**
   * Record request statuses.
   */
  public enum Status {
    REQUESTED,
    APPROVED,
    DECLINED,
    REVOKED
  }
}