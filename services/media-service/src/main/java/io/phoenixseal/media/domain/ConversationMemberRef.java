package io.phoenixseal.media.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

/** Local copy of a conversation membership, used to authorize media uploads and downloads. */
@Entity
@Table(name = "conversation_member_ref")
@IdClass(ConversationMemberRefId.class)
@Getter
@Setter
@ToString
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@NoArgsConstructor
public class ConversationMemberRef {

  @Id
  @EqualsAndHashCode.Include
  @Column(name = "conversation_id")
  private UUID conversationId;

  @Id
  @EqualsAndHashCode.Include
  @Column(name = "user_id")
  private UUID userId;
}
