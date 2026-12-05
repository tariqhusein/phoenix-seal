package io.phoenixseal.message.domain;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;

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
