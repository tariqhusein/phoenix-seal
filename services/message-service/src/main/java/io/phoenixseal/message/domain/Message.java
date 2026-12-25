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

/** One stored message row: ciphertext envelopes only, plus the request hash for replay checks. */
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

  @Column(name = "retention_type")
  private String retentionType;

  @Column(name = "retention_ttl_days")
  private Integer retentionTtlDays;

  @Column(name = "retention_max_messages")
  private Integer retentionMaxMessages;

  @Column(name = "retention_policy_from")
  private Instant retentionPolicyFrom;

  @Column(name = "media_id")
  private UUID mediaId;
}
