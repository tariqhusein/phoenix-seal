package io.phoenixseal.message.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

/**
 * Local projection of a conversation's current retention policy, learned from
 * conversation-service events. The message service never reads the conversation
 * service's database; this row is the copy it keeps.
 */
@Entity
@Table(name = "conversation_retention_policy")
@Getter
@Setter
@ToString
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@NoArgsConstructor
public class ConversationRetentionPolicy {

  @Id
  @EqualsAndHashCode.Include
  @Column(name = "conversation_id")
  private UUID conversationId;

  @Column(name = "retention_type")
  private String retentionType;

  @Column(name = "retention_ttl_days")
  private Integer retentionTtlDays;

  @Column(name = "retention_max_messages")
  private Integer retentionMaxMessages;

  @Column(name = "policy_from")
  private Instant policyFrom;

  @Column(name = "updated_at")
  private Instant updatedAt;
}
