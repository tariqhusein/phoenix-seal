package io.phoenixseal.conversation.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.phoenixseal.conversation.model.RetentionPolicy;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;

/**
 * Conversation entity representing a 1:1 or group conversation.
 */
@Entity
@Table(name = "conversation")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Conversation {

  @Id
  @Column(name = "id", nullable = false, updatable = false)
  private UUID id;

  @Column(name = "type", nullable = false, length = 20)
  @Enumerated(EnumType.STRING)
  private ConversationType type;

  @Column(name = "name", length = 200)
  private String name;

  @Column(name = "description", columnDefinition = "TEXT")
  private String description;

  @Column(name = "participant_limit", nullable = false)
  private int participantLimit;

  @Column(name = "retention_policy", nullable = false, columnDefinition = "TEXT")
  @Convert(converter = RetentionPolicyConverter.class)
  private RetentionPolicy retentionPolicy;

  @Column(name = "record_status", nullable = false, length = 20)
  @Enumerated(EnumType.STRING)
  private RecordStatus recordStatus;

  @Column(name = "created_by", nullable = false, updatable = false)
  private UUID createdBy;

  @Column(name = "created_at", nullable = false, updatable = false)
  private OffsetDateTime createdAt;

  @Column(name = "updated_at", nullable = false)
  private OffsetDateTime updatedAt;

  @Version
  @JsonIgnore
  private Long version;

  @OneToMany(mappedBy = "conversation", cascade = CascadeType.ALL, orphanRemoval = true)
  @Builder.Default
  @ToString.Exclude
  @EqualsAndHashCode.Exclude
  private List<Membership> memberships = new ArrayList<>();

  @PrePersist
  void onCreate() {
    if (id == null) {
      id = UUID.randomUUID();
    }
    if (createdAt == null) {
      createdAt = OffsetDateTime.now();
    }
    if (updatedAt == null) {
      updatedAt = OffsetDateTime.now();
    }
    if (participantLimit == 0) {
      participantLimit = 20;
    }
    if (retentionPolicy == null) {
      retentionPolicy = RetentionPolicy.defaultPolicy();
    }
    if (recordStatus == null) {
      recordStatus = RecordStatus.NONE;
    }
  }

  @PreUpdate
  void onUpdate() {
    updatedAt = OffsetDateTime.now();
  }

  /**
   * Conversation types.
   */
  public enum ConversationType {
    ONE_TO_ONE,
    GROUP
  }

  /**
   * Record status for retention exemption.
   */
  public enum RecordStatus {
    NONE,
    REQUESTED,
    APPROVED,
    REVOKED
  }
}