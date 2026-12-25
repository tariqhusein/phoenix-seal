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
 * Record of a short-lived presigned URL issued for one media attachment.
 *
 * <p>Each URL is scoped to a single blob key and a single operation (upload or download) and
 * expires after its operation's TTL.
 */
@Entity
@Table(name = "presigned_urls")
@Getter
@Setter
@ToString
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
@NoArgsConstructor
public class PresignedUrl {

  /** Unique identifier for the presigned URL row. */
  @EqualsAndHashCode.Include
  @Id
  @Column(name = "presigned_url_id")
  private UUID presignedUrlId;

  /** Reference to the media attachment this URL applies to. */
  @Column(name = "media_id", nullable = false)
  private UUID mediaId;

  /** Object storage key the URL is scoped to. */
  @Column(name = "blob_key", nullable = false, length = 255)
  private String blobKey;

  /** Operation the URL permits. */
  @Column(name = "operation", nullable = false, length = 20)
  @Enumerated(EnumType.STRING)
  private Operation operation;

  /** The signed URL string. */
  @Column(name = "url", nullable = false, columnDefinition = "text")
  private String url;

  /** Instant when the signed URL expires. */
  @Column(name = "expires_at", nullable = false)
  private Instant expiresAt;

  /** Scope of the URL usage (single blob, single operation). */
  @Column(name = "scope", nullable = false, length = 50)
  private String scope;

  /** Timestamp when the presigned URL record was created. */
  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  /** Operations a presigned URL can permit. */
  public enum Operation {
    /** URL for uploading a ciphertext blob to object storage. */
    UPLOAD,
    /** URL for downloading a ciphertext blob from object storage. */
    DOWNLOAD
  }
}