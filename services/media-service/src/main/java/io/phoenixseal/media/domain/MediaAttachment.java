package io.phoenixseal.media.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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
 * Media attachment entity representing an encrypted blob in storage.
 *
 * <p>Each attachment starts {@code PENDING} while the client uploads ciphertext and becomes
 * {@code CONFIRMED} once the client confirms and the object is verified in storage.
 */
@Entity
@Table(name = "media_attachments")
@Getter
@Setter
@ToString
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@NoArgsConstructor
public class MediaAttachment {

  /** Unique identifier for the media attachment. */
  @EqualsAndHashCode.Include
  @Id
  @Column(name = "media_id")
  private UUID mediaId;

  /** Conversation this media belongs to. */
  @Column(name = "conversation_id", nullable = false)
  private UUID conversationId;

  /** User who uploaded the media. */
  @Column(name = "uploader_id", nullable = false)
  private UUID uploaderId;

  /** Declared size of the media blob in bytes. */
  @Column(name = "size_bytes", nullable = false)
  private long sizeBytes;

  /** Object storage key of the ciphertext blob. */
  @Column(name = "ciphertext_ref", nullable = false, length = 255)
  private String ciphertextRef;

  /** Current status of the media upload lifecycle. */
  @Column(name = "status", nullable = false, length = 20)
  @Enumerated(EnumType.STRING)
  private Status status;

  /** Timestamp when the media was created. */
  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  /** Timestamp when the media was confirmed and registered. */
  @Column(name = "confirmed_at")
  private Instant confirmedAt;

  /** Lifecycle states of a media attachment. */
  public enum Status {
    /** Upload initiated, awaiting client confirmation. */
    PENDING,
    /** Client confirmed the upload and the blob was verified in storage. */
    CONFIRMED
  }
}