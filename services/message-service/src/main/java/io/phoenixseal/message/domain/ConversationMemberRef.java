package io.phoenixseal.message.domain;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import jakarta.persistence.Id;
import lombok.Getter;
import lombok.Setter;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;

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
