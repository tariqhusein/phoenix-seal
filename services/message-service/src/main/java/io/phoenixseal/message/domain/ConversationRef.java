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
 * Local copy of a conversation, so the message service never reads the conversation service's DB.
 */
@Entity
@Table(name = "conversation_ref")
@Getter
@Setter
@ToString
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@NoArgsConstructor
public class ConversationRef {

  @Id
  @EqualsAndHashCode.Include
  @Column(name = "conversation_id")
  private UUID conversationId;

  @Column(name = "created_at")
  private Instant createdAt;
}
