package io.phoenixseal.message.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

/** Per-conversation sequence counter that allocates {@code seq} inside the send transaction. */
@Entity
@Table(name = "conversation_sequences")
@Getter
@Setter
@ToString
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@NoArgsConstructor
public class ConversationSequences {

  @Id
  @EqualsAndHashCode.Include
  @Column(name = "conversation_id")
  private UUID conversationId;

  @Column(name = "last_seq")
  private Long lastSeq;
}
