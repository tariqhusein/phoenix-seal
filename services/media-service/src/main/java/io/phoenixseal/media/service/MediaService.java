package io.phoenixseal.media.service;

import io.minio.CopyObjectArgs;
import io.minio.CopySource;
import io.minio.GetPresignedObjectUrlArgs;
import io.minio.MinioClient;
import io.minio.RemoveObjectArgs;
import io.minio.StatObjectArgs;
import io.minio.StatObjectResponse;
import io.minio.errors.ErrorResponseException;
import io.minio.http.Method;
import io.phoenixseal.common.web.RequestRejectedException;
import io.phoenixseal.contracts.problem.ProblemField;
import io.phoenixseal.media.config.MinioBucketInitializer;
import io.phoenixseal.media.domain.MediaAttachment;
import io.phoenixseal.media.domain.MediaAttachment.Status;
import io.phoenixseal.media.domain.PresignedUrl;
import io.phoenixseal.media.domain.PresignedUrl.Operation;
import io.phoenixseal.media.repository.ConversationMemberRefRepository;
import io.phoenixseal.media.repository.MediaAttachmentRepository;
import io.phoenixseal.media.repository.PresignedUrlRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Core media service: issues presigned upload/download URLs, confirms and registers confirmed
 * attachments, and removes blobs and metadata idempotently on deletion linkage.
 *
 * <p>Media bytes flow client-to-storage directly; this service never transits media bytes and
 * stores only metadata and opaque object keys.
 */
@Service
public class MediaService {

  private static final Logger log = LoggerFactory.getLogger(MediaService.class);
  private static final String URL_SCOPE = "single-use";
  private static final String PENDING_KEY_PREFIX = "media/pending/";
  private static final String CONFIRMED_KEY_PREFIX = "media/";

  private final MediaAttachmentRepository attachments;
  private final PresignedUrlRepository presignedUrls;
  private final MinioClient minioClient;
  private final MinioClient presignClient;
  private final MinioBucketInitializer bucketInitializer;
  private final ConversationMemberRefRepository members;
  private final MediaMetrics metrics;
  private final String bucketName;
  private final long uploadTtlSeconds;
  private final long downloadTtlSeconds;
  private final long maxMediaBytes;

  /**
   * Wires the media service to its repositories, MinIO client, metrics, and TTL configuration.
   *
   * @param attachments the media attachment repository
   * @param presignedUrls the presigned URL repository
   * @param minioClient the MinIO client used for object checks, copies, and removals
   * @param presignClient the MinIO client used to sign client-facing URLs at the public endpoint
   * @param bucketInitializer the retryable bucket and lifecycle provisioner
   * @param members the conversation membership projection repository
   * @param metrics the media-flow metrics
   * @param bucketName the object storage bucket name
   * @param uploadTtlSeconds presigned upload URL TTL in seconds
   * @param downloadTtlSeconds presigned download URL TTL in seconds
   * @param maxMediaBytes maximum allowed media blob size in bytes
   */
  public MediaService(
      MediaAttachmentRepository attachments,
      PresignedUrlRepository presignedUrls,
      @Qualifier("minioClient") MinioClient minioClient,
      @Qualifier("presignMinioClient") MinioClient presignClient,
      MinioBucketInitializer bucketInitializer,
      ConversationMemberRefRepository members,
      MediaMetrics metrics,
      @Value("${phoenixseal.media.minio.bucket:phoenixseal-media}") String bucketName,
      @Value("${phoenixseal.media.upload-ttl-seconds:120}") long uploadTtlSeconds,
      @Value("${phoenixseal.media.download-ttl-seconds:60}") long downloadTtlSeconds,
      @Value("${phoenixseal.media.max-size-bytes:10485760}") long maxMediaBytes) {
    this.attachments = attachments;
    this.presignedUrls = presignedUrls;
    this.minioClient = minioClient;
    this.presignClient = presignClient;
    this.bucketInitializer = bucketInitializer;
    this.members = members;
    this.metrics = metrics;
    this.bucketName = bucketName;
    this.uploadTtlSeconds = uploadTtlSeconds;
    this.downloadTtlSeconds = downloadTtlSeconds;
    this.maxMediaBytes = maxMediaBytes;
  }

  /**
   * Issues a short-lived presigned PUT URL scoped to exactly one new blob for a conversation
   * participant. Refuses declared sizes outside {@code 1..maxMediaBytes} before any URL is issued.
   *
   * @param request the upload request (conversation id and declared size)
   * @param uploaderId the authenticated uploader user id from {@code X-User-Id}
   * @return the new media id plus the signed PUT URL and TTL
   */
  @Transactional
  public MediaUploadResponse generateUploadUrl(MediaUploadRequest request, UUID uploaderId) {
    if (request == null) {
      throw validationFailed(List.of(field("/", "required", "request body is required")));
    }
    List<ProblemField> errors = new ArrayList<>();
    if (request.getConversationId() == null) {
      errors.add(field("/conversationId", "required", "required"));
    }
    if (uploaderId == null) {
      errors.add(field("/header/X-User-Id", "required", "required"));
    }
    Long declaredSize = request.getSizeBytes();
    boolean oversizeDeclared = false;
    if (declaredSize == null) {
      errors.add(field("/sizeBytes", "required", "required"));
    } else if (declaredSize < 1) {
      errors.add(field("/sizeBytes", "invalid-format", "must be at least 1"));
    } else if (declaredSize > maxMediaBytes) {
      errors.add(
          field("/sizeBytes", "too-large", "must be at most " + maxMediaBytes + " bytes"));
      oversizeDeclared = true;
    }
    if (!errors.isEmpty()) {
      if (oversizeDeclared) {
        metrics.oversizeRefused();
      }
      throw validationFailed(errors);
    }

    UUID conversationId = request.getConversationId();
    if (!members.existsByConversationIdAndUserId(conversationId, uploaderId)) {
      throw new RequestRejectedException(
          403, "forbidden", "Caller is not a participant of the conversation", null);
    }

    ensureStorageAvailable();
    UUID mediaId = UUID.randomUUID();
    String blobKey = pendingKey(mediaId);
    final String url = presign(Method.PUT, blobKey, uploadTtlSeconds);
    Instant now = Instant.now();

    MediaAttachment attachment = new MediaAttachment();
    attachment.setMediaId(mediaId);
    attachment.setConversationId(conversationId);
    attachment.setUploaderId(uploaderId);
    attachment.setSizeBytes(declaredSize);
    attachment.setCiphertextRef(blobKey);
    attachment.setStatus(Status.PENDING);
    attachment.setCreatedAt(now);
    attachments.save(attachment);

    PresignedUrl presigned = new PresignedUrl();
    presigned.setPresignedUrlId(UUID.randomUUID());
    presigned.setMediaId(mediaId);
    presigned.setBlobKey(blobKey);
    presigned.setOperation(Operation.UPLOAD);
    presigned.setUrl(url);
    presigned.setExpiresAt(now.plusSeconds(uploadTtlSeconds));
    presigned.setScope(URL_SCOPE);
    presigned.setCreatedAt(now);
    presignedUrls.save(presigned);

    metrics.urlsIssued();
    return new MediaUploadResponse(mediaId, url, uploadTtlSeconds);
  }

  /**
   * Confirms an upload after verifying the blob exists in storage and does not exceed the cap or
   * the declared size. Oversize or empty objects are never registered, and oversize blobs are
   * removed immediately.
   *
   * @param mediaId the media attachment id
   * @param callerUserId the authenticated caller user id
   * @return confirmation outcome
   */
  @Transactional
  public MediaConfirmationResponse confirmUpload(UUID mediaId, UUID callerUserId) {
    MediaAttachment attachment =
        attachments
            .findByMediaId(mediaId)
            .orElseThrow(() -> notFound());
    if (callerUserId == null || !callerUserId.equals(attachment.getUploaderId())) {
      throw notFound();
    }
    if (attachment.getStatus() == Status.CONFIRMED) {
      return new MediaConfirmationResponse(mediaId, Status.CONFIRMED.name(), true);
    }

    Instant now = Instant.now();
    recordExpiredPreviousUrl(mediaId, Operation.UPLOAD, now);
    String pendingKey = attachment.getCiphertextRef();

    StatObjectResponse stat;
    try {
      stat =
          minioClient.statObject(
              StatObjectArgs.builder().bucket(bucketName).object(pendingKey).build());
    } catch (ErrorResponseException e) {
      String code = errorCode(e);
      if ("NoSuchKey".equals(code) || "NoSuchObject".equals(code)) {
        throw uploadIncomplete();
      }
      throw storageUnavailable();
    } catch (Exception e) {
      throw storageUnavailable(e);
    }

    long actualSize = stat.size();
    if (actualSize <= 0) {
      removeObject(pendingKey);
      throw uploadIncomplete();
    }
    if (actualSize > maxMediaBytes || actualSize > attachment.getSizeBytes()) {
      metrics.oversizeRefused();
      removeObject(pendingKey);
      throw new RequestRejectedException(
          400, "payload-too-large", "Uploaded object exceeds the allowed size", null);
    }

    String confirmedKey = confirmedKey(mediaId);
    copyObject(pendingKey, confirmedKey);
    attachment.setCiphertextRef(confirmedKey);
    attachment.setStatus(Status.CONFIRMED);
    attachment.setConfirmedAt(now);
    try {
      attachments.save(attachment);
    } catch (RuntimeException e) {
      removeObjectQuietly(confirmedKey);
      throw e;
    }
    removeObjectQuietly(pendingKey);
    metrics.urlsConfirmed();
    return new MediaConfirmationResponse(mediaId, Status.CONFIRMED.name(), true);
  }

  /**
   * Issues a short-lived presigned GET URL for a confirmed media attachment. Non-participants and
   * unknown or unconfirmed media receive the same 404 so existence never leaks.
   *
   * @param mediaId the media attachment id
   * @param callerUserId the authenticated caller user id
   * @return the signed GET URL and TTL
   */
  @Transactional
  public MediaDownloadResponse generateDownloadUrl(UUID mediaId, UUID callerUserId) {
    MediaAttachment attachment =
        attachments
            .findByMediaId(mediaId)
            .filter(a -> a.getStatus() == Status.CONFIRMED)
            .orElseThrow(() -> notFound());
    if (callerUserId == null
        || !members.existsByConversationIdAndUserId(
            attachment.getConversationId(), callerUserId)) {
      throw notFound();
    }

    Instant now = Instant.now();
    recordExpiredPreviousUrl(mediaId, Operation.DOWNLOAD, now);

    try {
      minioClient.statObject(
          StatObjectArgs.builder().bucket(bucketName).object(attachment.getCiphertextRef())
              .build());
    } catch (ErrorResponseException e) {
      String code = errorCode(e);
      if ("NoSuchKey".equals(code) || "NoSuchObject".equals(code)) {
        throw notFound();
      }
      throw storageUnavailable();
    } catch (Exception e) {
      throw storageUnavailable(e);
    }

    String url = presign(Method.GET, attachment.getCiphertextRef(), downloadTtlSeconds);
    PresignedUrl presigned = new PresignedUrl();
    presigned.setPresignedUrlId(UUID.randomUUID());
    presigned.setMediaId(mediaId);
    presigned.setBlobKey(attachment.getCiphertextRef());
    presigned.setOperation(Operation.DOWNLOAD);
    presigned.setUrl(url);
    presigned.setExpiresAt(now.plusSeconds(downloadTtlSeconds));
    presigned.setScope(URL_SCOPE);
    presigned.setCreatedAt(now);
    presignedUrls.save(presigned);

    metrics.downloadsServed();
    metrics.downloadsIssued();
    return new MediaDownloadResponse(url, downloadTtlSeconds);
  }

  /**
   * Removes the blob and metadata rows for a media attachment idempotently. Unknown media is a
   * no-op; storage failures propagate so the deletion-linkage consumer can retry.
   *
   * @param mediaId the media attachment id to delete
   */
  @Transactional
  public void deleteBlob(UUID mediaId) {
    if (mediaId == null) {
      return;
    }
    Optional<MediaAttachment> found = attachments.findByMediaId(mediaId);
    if (found.isEmpty()) {
      return;
    }
    MediaAttachment attachment = found.get();
    removeObject(attachment.getCiphertextRef());
    presignedUrls.deleteByMediaId(mediaId);
    attachments.delete(attachment);
  }

  /**
   * Returns confirmed attachment metadata for internal message registration checks.
   *
   * @param mediaId the media attachment id
   * @return confirmed attachment metadata
   */
  @Transactional(readOnly = true)
  public InternalMediaResponse getConfirmedMedia(UUID mediaId) {
    MediaAttachment attachment =
        attachments
            .findByMediaId(mediaId)
            .filter(a -> a.getStatus() == Status.CONFIRMED)
            .orElseThrow(() -> notFound());
    return new InternalMediaResponse(
        attachment.getMediaId(),
        attachment.getConversationId(),
        attachment.getUploaderId(),
        attachment.getSizeBytes(),
        attachment.getStatus().name());
  }

  private void recordExpiredPreviousUrl(UUID mediaId, Operation operation, Instant now) {
    presignedUrls
        .findTopByMediaIdAndOperationOrderByCreatedAtDesc(mediaId, operation)
        .filter(url -> url.getExpiresAt() != null && !url.getExpiresAt().isAfter(now))
        .ifPresent(url -> metrics.expiredUrlFailure());
  }

  private void ensureStorageAvailable() {
    try {
      bucketInitializer.ensureProvisioned();
    } catch (Exception e) {
      throw storageUnavailable(e);
    }
  }

  private String presign(Method method, String blobKey, long ttlSeconds) {
    try {
      return presignClient.getPresignedObjectUrl(
          GetPresignedObjectUrlArgs.builder()
              .method(method)
              .bucket(bucketName)
              .object(blobKey)
              .expiry((int) ttlSeconds, TimeUnit.SECONDS)
              .build());
    } catch (Exception e) {
      throw storageUnavailable(e);
    }
  }

  private void copyObject(String sourceKey, String destinationKey) {
    try {
      minioClient.copyObject(
          CopyObjectArgs.builder()
              .bucket(bucketName)
              .object(destinationKey)
              .source(CopySource.builder().bucket(bucketName).object(sourceKey).build())
              .build());
    } catch (Exception e) {
      throw storageUnavailable(e);
    }
  }

  private void removeObjectQuietly(String blobKey) {
    try {
      removeObject(blobKey);
    } catch (RequestRejectedException e) {
      log.warn("Pending upload key {} could not be removed; lifecycle will expire it", blobKey);
    }
  }

  private static String pendingKey(UUID mediaId) {
    return PENDING_KEY_PREFIX + mediaId + ".dat";
  }

  private static String confirmedKey(UUID mediaId) {
    return CONFIRMED_KEY_PREFIX + mediaId + ".dat";
  }

  private void removeObject(String blobKey) {
    try {
      minioClient.removeObject(
          RemoveObjectArgs.builder().bucket(bucketName).object(blobKey).build());
    } catch (ErrorResponseException e) {
      String code = errorCode(e);
      if (!"NoSuchKey".equals(code)
          && !"NoSuchObject".equals(code)
          && !"NoSuchBucket".equals(code)) {
        throw storageUnavailable(e);
      }
    } catch (Exception e) {
      throw storageUnavailable(e);
    }
  }

  private static String errorCode(ErrorResponseException e) {
    if (e.errorResponse() == null) {
      return null;
    }
    return e.errorResponse().code();
  }

  private static RequestRejectedException notFound() {
    return new RequestRejectedException(404, "not-found", "Unknown media", null);
  }

  private static RequestRejectedException uploadIncomplete() {
    return new RequestRejectedException(
        400, "validation-failed", "Uploaded object is missing or empty", null);
  }

  private static RequestRejectedException storageUnavailable() {
    return new RequestRejectedException(
        503, "service-unavailable", "Object storage is unavailable", null);
  }

  private static RequestRejectedException storageUnavailable(Exception cause) {
    log.warn(
        "Object storage operation failed: {}: {}",
        cause.getClass().getSimpleName(),
        cause.getMessage());
    return storageUnavailable();
  }

  private static RequestRejectedException validationFailed(List<ProblemField> errors) {
    return new RequestRejectedException(
        400, "validation-failed", "The request body is not acceptable", errors);
  }

  private static ProblemField field(String pointer, String code, String detail) {
    ProblemField field = new ProblemField();
    field.setPointer(pointer);
    field.setCode(code);
    field.setDetail(detail);
    return field;
  }
}
