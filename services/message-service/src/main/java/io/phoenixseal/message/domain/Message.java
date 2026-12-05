package io.phoenixseal.message.domain;

import java.time.Instant;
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
@Table(name = "messages")
@Getter
@Setter
@ToString
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@NoArgsConstructor
public class Message {

    @Id
    @EqualsAndHashCode.Include
    @Column(name = "message_id")
    private UUID messageId;

    @Column(name = "conversation_id")
    private UUID conversationId;

    @Column(name = "seq")
    private Long seq;

    @Column(name = "sender_user_id")
    private UUID senderUserId;

    @Column(name = "sender_device_id")
    private UUID senderDeviceId;

    @Column(name = "client_message_id")
    private String clientMessageId;

    @Column(name = "content_type")
    private String contentType;

    @Column(name = "envelopes", columnDefinition = "jsonb")
    private String envelopes;

    @Column(name = "request_hash")
    private String requestHash;

    @Column(name = "created_at")
    private Instant createdAt;
}
