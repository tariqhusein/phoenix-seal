package io.phoenixseal.media.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.minio.CopyObjectArgs;
import io.minio.GetPresignedObjectUrlArgs;
import io.minio.MinioClient;
import io.minio.RemoveObjectArgs;
import io.minio.StatObjectArgs;
import io.minio.StatObjectResponse;
import io.minio.errors.ErrorResponseException;
import io.minio.http.Method;
import io.minio.messages.ErrorResponse;
import io.phoenixseal.common.web.RequestRejectedException;
import io.phoenixseal.media.config.MinioBucketInitializer;
import io.phoenixseal.media.domain.MediaAttachment;
import io.phoenixseal.media.domain.MediaAttachment.Status;
import io.phoenixseal.media.domain.PresignedUrl;
import io.phoenixseal.media.domain.PresignedUrl.Operation;
import io.phoenixseal.media.repository.ConversationMemberRefRepository;
import io.phoenixseal.media.repository.MediaAttachmentRepository;
import io.phoenixseal.media.repository.PresignedUrlRepository;
import java.io.IOException;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

class MediaServiceTest {

  private static final String BUCKET = "phoenixseal-media";
  private static final String PRESIGNED_PUT = "http://minio:9000/presigned-put";
  private static final String PRESIGNED_GET = "http://minio:9000/presigned-get";
  private static final long MAX_BYTES = 10_485_760L;
  private static final long UPLOAD_TTL = 120L;
  private static final long DOWNLOAD_TTL = 60L;
  private static final UUID CONVERSATION_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000001");
  private static final UUID USER_ID = UUID.fromString("00000000-0000-4000-8000-000000000011");
  private static final UUID OTHER_USER_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000012");
  private static final UUID MEDIA_ID = UUID.fromString("00000000-0000-4000-8000-000000000901");

  private MediaAttachmentRepository attachments;
  private PresignedUrlRepository presignedUrls;
  private MinioClient minioClient;
  private MinioBucketInitializer bucketInitializer;
  private ConversationMemberRefRepository members;
  private SimpleMeterRegistry registry;
  private MediaMetrics metrics;
  private MediaService service;

  @BeforeEach
  void setUp() {
    attachments = mock(MediaAttachmentRepository.class);
    presignedUrls = mock(PresignedUrlRepository.class);
    minioClient = mock(MinioClient.class);
    bucketInitializer = mock(MinioBucketInitializer.class);
    members = mock(ConversationMemberRefRepository.class);
    registry = new SimpleMeterRegistry();
    metrics = new MediaMetrics(registry, attachments, UPLOAD_TTL);
    service =
        new MediaService(
            attachments,
            presignedUrls,
            minioClient,
            minioClient,
            bucketInitializer,
            members,
            metrics,
            BUCKET,
            UPLOAD_TTL,
            DOWNLOAD_TTL,
            MAX_BYTES);
  }

  @Test
  void generateUploadUrlIssuesPutUrlAndStoresPendingAttachment() throws Exception {
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(minioClient.bucketExists(any())).thenReturn(true);
    when(minioClient.getPresignedObjectUrl(any())).thenReturn(PRESIGNED_PUT);
    Instant before = Instant.now();

    MediaUploadResponse response = service.generateUploadUrl(uploadRequest(2048L), USER_ID);

    assertThat(response.getPresignedUrl()).isEqualTo(PRESIGNED_PUT);
    assertThat(response.getTtlSeconds()).isEqualTo(UPLOAD_TTL);
    assertThat(response.getMediaId()).isNotNull();
    Instant after = Instant.now();

    ArgumentCaptor<GetPresignedObjectUrlArgs> presignCaptor =
        ArgumentCaptor.forClass(GetPresignedObjectUrlArgs.class);
    verify(minioClient).getPresignedObjectUrl(presignCaptor.capture());
    String expectedKey = "media/pending/" + response.getMediaId() + ".dat";
    assertThat(presignCaptor.getValue().method()).isEqualTo(Method.PUT);
    assertThat(presignCaptor.getValue().bucket()).isEqualTo(BUCKET);
    assertThat(presignCaptor.getValue().object()).isEqualTo(expectedKey);
    assertThat(presignCaptor.getValue().expiry()).isEqualTo((int) UPLOAD_TTL);

    ArgumentCaptor<MediaAttachment> attachmentCaptor =
        ArgumentCaptor.forClass(MediaAttachment.class);
    ArgumentCaptor<PresignedUrl> urlCaptor = ArgumentCaptor.forClass(PresignedUrl.class);
    InOrder order = inOrder(attachments, presignedUrls);
    order.verify(attachments).save(attachmentCaptor.capture());
    order.verify(presignedUrls).save(urlCaptor.capture());

    MediaAttachment attachment = attachmentCaptor.getValue();
    assertThat(attachment.getMediaId()).isEqualTo(response.getMediaId());
    assertThat(attachment.getConversationId()).isEqualTo(CONVERSATION_ID);
    assertThat(attachment.getUploaderId()).isEqualTo(USER_ID);
    assertThat(attachment.getSizeBytes()).isEqualTo(2048L);
    assertThat(attachment.getCiphertextRef()).isEqualTo(expectedKey);
    assertThat(attachment.getStatus()).isEqualTo(Status.PENDING);
    assertThat(attachment.getCreatedAt()).isBetween(before, after);

    PresignedUrl presigned = urlCaptor.getValue();
    assertThat(presigned.getPresignedUrlId()).isNotNull();
    assertThat(presigned.getMediaId()).isEqualTo(response.getMediaId());
    assertThat(presigned.getBlobKey()).isEqualTo(expectedKey);
    assertThat(presigned.getOperation()).isEqualTo(Operation.UPLOAD);
    assertThat(presigned.getUrl()).isEqualTo(PRESIGNED_PUT);
    assertThat(presigned.getScope()).isEqualTo("single-use");
    assertThat(presigned.getExpiresAt())
        .isBetween(before.plusSeconds(UPLOAD_TTL), after.plusSeconds(UPLOAD_TTL));

    assertThat(counter("media.urls.issued")).isEqualTo(1.0);
  }

  @Test
  void generateUploadUrlDeclaredOversizeRefusesAndStoresNothing() {
    RequestRejectedException rejected =
        expectRejected(() -> service.generateUploadUrl(uploadRequest(MAX_BYTES + 1), USER_ID));

    assertThat(rejected.getStatus()).isEqualTo(400);
    assertThat(rejected.getCode()).isEqualTo("validation-failed");
    assertThat(rejected.getErrors()).hasSize(1);
    assertThat(rejected.getErrors().get(0).getPointer()).isEqualTo("/sizeBytes");
    assertThat(rejected.getErrors().get(0).getCode()).isEqualTo("too-large");
    verifyNoInteractions(minioClient);
    verifyNoInteractions(attachments);
    verifyNoInteractions(presignedUrls);
    assertThat(counter("media.oversize.refused")).isEqualTo(1.0);
    assertThat(counter("media.urls.issued")).isZero();
  }

  @Test
  void generateUploadUrlRejectsMissingConversationAndSize() {
    MediaUploadRequest request = new MediaUploadRequest();

    RequestRejectedException rejected =
        expectRejected(() -> service.generateUploadUrl(request, USER_ID));

    assertThat(rejected.getStatus()).isEqualTo(400);
    assertThat(rejected.getErrors())
        .extracting("pointer")
        .containsExactly("/conversationId", "/sizeBytes");
    verifyNoInteractions(minioClient);
    verifyNoInteractions(attachments);
  }

  @Test
  void generateUploadUrlNonParticipantReturns403AndStoresNothing() {
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(false);

    RequestRejectedException rejected =
        expectRejected(() -> service.generateUploadUrl(uploadRequest(1024L), USER_ID));

    assertThat(rejected.getStatus()).isEqualTo(403);
    assertThat(rejected.getCode()).isEqualTo("forbidden");
    verifyNoInteractions(minioClient);
    verifyNoInteractions(attachments);
    verifyNoInteractions(presignedUrls);
  }

  @Test
  void generateUploadUrlStorageUnavailableReturns503WithoutStoring() throws Exception {
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    doThrow(new IOException("minio down")).when(bucketInitializer).ensureProvisioned();

    RequestRejectedException rejected =
        expectRejected(() -> service.generateUploadUrl(uploadRequest(1024L), USER_ID));

    assertThat(rejected.getStatus()).isEqualTo(503);
    assertThat(rejected.getCode()).isEqualTo("service-unavailable");
    verifyNoInteractions(attachments);
    verifyNoInteractions(presignedUrls);
  }

  @Test
  void generateUploadUrlCallsBucketProvisioningBeforePresigning() throws Exception {
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(minioClient.getPresignedObjectUrl(any())).thenReturn(PRESIGNED_PUT);

    service.generateUploadUrl(uploadRequest(1024L), USER_ID);

    InOrder order = inOrder(bucketInitializer, minioClient);
    order.verify(bucketInitializer).ensureProvisioned();
    order.verify(minioClient).getPresignedObjectUrl(any());
  }

  @Test
  void generateUploadUrlPresignFailureReturns503WithoutStoring() throws Exception {
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(minioClient.bucketExists(any())).thenReturn(true);
    when(minioClient.getPresignedObjectUrl(any())).thenThrow(new IOException("sign failed"));

    RequestRejectedException rejected =
        expectRejected(() -> service.generateUploadUrl(uploadRequest(1024L), USER_ID));

    assertThat(rejected.getStatus()).isEqualTo(503);
    verifyNoInteractions(attachments);
    verifyNoInteractions(presignedUrls);
  }

  @Test
  void confirmUploadVerifiesObjectAndRegistersConfirmedAttachment() throws Exception {
    MediaAttachment attachment = pendingAttachment(MEDIA_ID, 1024L);
    when(attachments.findByMediaId(MEDIA_ID)).thenReturn(Optional.of(attachment));
    when(minioClient.statObject(any())).thenReturn(statResponse(1024L));
    PresignedUrl expired = new PresignedUrl();
    expired.setExpiresAt(Instant.now().minusSeconds(5));
    when(presignedUrls.findTopByMediaIdAndOperationOrderByCreatedAtDesc(
            MEDIA_ID, Operation.UPLOAD))
        .thenReturn(Optional.of(expired));

    MediaConfirmationResponse response = service.confirmUpload(MEDIA_ID, USER_ID);

    assertThat(response.getMediaId()).isEqualTo(MEDIA_ID);
    assertThat(response.getStatus()).isEqualTo("CONFIRMED");
    assertThat(response.isConfirmed()).isTrue();
    assertThat(attachment.getStatus()).isEqualTo(Status.CONFIRMED);
    assertThat(attachment.getConfirmedAt()).isNotNull();
    verify(attachments).save(attachment);
    verify(minioClient)
        .statObject(
            StatObjectArgs.builder()
                .bucket(BUCKET)
                .object("media/pending/" + MEDIA_ID + ".dat")
                .build());
    ArgumentCaptor<CopyObjectArgs> copyCaptor = ArgumentCaptor.forClass(CopyObjectArgs.class);
    verify(minioClient).copyObject(copyCaptor.capture());
    assertThat(copyCaptor.getValue().bucket()).isEqualTo(BUCKET);
    assertThat(copyCaptor.getValue().object()).isEqualTo("media/" + MEDIA_ID + ".dat");
    assertThat(copyCaptor.getValue().source().bucket()).isEqualTo(BUCKET);
    assertThat(copyCaptor.getValue().source().object())
        .isEqualTo("media/pending/" + MEDIA_ID + ".dat");
    ArgumentCaptor<RemoveObjectArgs> removeCaptor = ArgumentCaptor.forClass(RemoveObjectArgs.class);
    verify(minioClient).removeObject(removeCaptor.capture());
    assertThat(removeCaptor.getValue().object()).isEqualTo("media/pending/" + MEDIA_ID + ".dat");
    assertThat(attachment.getCiphertextRef()).isEqualTo("media/" + MEDIA_ID + ".dat");
    assertThat(counter("media.urls.confirmed")).isEqualTo(1.0);
    assertThat(counter("media.expired.url.failures")).isEqualTo(1.0);
  }

  @Test
  void confirmUploadCopyFailureReturns503AndKeepsPending() throws Exception {
    MediaAttachment attachment = pendingAttachment(MEDIA_ID, 1024L);
    when(attachments.findByMediaId(MEDIA_ID)).thenReturn(Optional.of(attachment));
    when(minioClient.statObject(any())).thenReturn(statResponse(1024L));
    when(minioClient.copyObject(any())).thenThrow(new IOException("minio down"));

    RequestRejectedException rejected =
        expectRejected(() -> service.confirmUpload(MEDIA_ID, USER_ID));

    assertThat(rejected.getStatus()).isEqualTo(503);
    assertThat(rejected.getCode()).isEqualTo("service-unavailable");
    assertThat(attachment.getStatus()).isEqualTo(Status.PENDING);
    assertThat(attachment.getCiphertextRef()).isEqualTo("media/pending/" + MEDIA_ID + ".dat");
    verify(attachments, never()).save(any());
    verify(minioClient, never()).removeObject(any());
    assertThat(counter("media.urls.confirmed")).isZero();
  }

  @Test
  void confirmUploadAlreadyConfirmedIsIdempotent() {
    MediaAttachment attachment = pendingAttachment(MEDIA_ID, 1024L);
    attachment.setStatus(Status.CONFIRMED);
    when(attachments.findByMediaId(MEDIA_ID)).thenReturn(Optional.of(attachment));

    MediaConfirmationResponse response = service.confirmUpload(MEDIA_ID, USER_ID);

    assertThat(response.isConfirmed()).isTrue();
    verifyNoInteractions(minioClient);
    verify(attachments, never()).save(any());
  }

  @Test
  void confirmUploadUnknownOrNonOwnerReturns404() {
    when(attachments.findByMediaId(MEDIA_ID)).thenReturn(Optional.empty());

    RequestRejectedException unknown =
        expectRejected(() -> service.confirmUpload(MEDIA_ID, USER_ID));
    assertNotFound(unknown);

    MediaAttachment attachment = pendingAttachment(MEDIA_ID, 1024L);
    when(attachments.findByMediaId(MEDIA_ID)).thenReturn(Optional.of(attachment));
    RequestRejectedException nonOwner =
        expectRejected(() -> service.confirmUpload(MEDIA_ID, OTHER_USER_ID));
    assertNotFound(nonOwner);
    verifyNoInteractions(minioClient);
    verify(attachments, never()).save(any());
  }

  @Test
  void confirmUploadMissingObjectIsIncompleteAndNeverRegisters() throws Exception {
    MediaAttachment attachment = pendingAttachment(MEDIA_ID, 1024L);
    when(attachments.findByMediaId(MEDIA_ID)).thenReturn(Optional.of(attachment));
    when(minioClient.statObject(any())).thenThrow(minioError("NoSuchKey"));

    RequestRejectedException rejected =
        expectRejected(() -> service.confirmUpload(MEDIA_ID, USER_ID));

    assertThat(rejected.getStatus()).isEqualTo(400);
    assertThat(rejected.getCode()).isEqualTo("validation-failed");
    assertThat(attachment.getStatus()).isEqualTo(Status.PENDING);
    verify(attachments, never()).save(any());
    assertThat(counter("media.urls.confirmed")).isZero();
  }

  @Test
  void confirmUploadEmptyObjectIsIncompleteRemovesBlobAndNeverRegisters() throws Exception {
    MediaAttachment attachment = pendingAttachment(MEDIA_ID, 1024L);
    when(attachments.findByMediaId(MEDIA_ID)).thenReturn(Optional.of(attachment));
    when(minioClient.statObject(any())).thenReturn(statResponse(0L));

    RequestRejectedException rejected =
        expectRejected(() -> service.confirmUpload(MEDIA_ID, USER_ID));

    assertThat(rejected.getStatus()).isEqualTo(400);
    assertThat(rejected.getCode()).isEqualTo("validation-failed");
    ArgumentCaptor<RemoveObjectArgs> removeCaptor = ArgumentCaptor.forClass(RemoveObjectArgs.class);
    verify(minioClient).removeObject(removeCaptor.capture());
    assertThat(removeCaptor.getValue().object())
        .isEqualTo("media/pending/" + MEDIA_ID + ".dat");
    assertThat(removeCaptor.getValue().bucket()).isEqualTo(BUCKET);
    assertThat(attachment.getStatus()).isEqualTo(Status.PENDING);
    verify(attachments, never()).save(any());
  }

  @Test
  void confirmUploadActualOversizeIsRefusedBlobRemovedAndNeverRegisters() throws Exception {
    MediaAttachment attachment = pendingAttachment(MEDIA_ID, 1024L);
    when(attachments.findByMediaId(MEDIA_ID)).thenReturn(Optional.of(attachment));
    when(minioClient.statObject(any())).thenReturn(statResponse(2048L));

    RequestRejectedException rejected =
        expectRejected(() -> service.confirmUpload(MEDIA_ID, USER_ID));

    assertThat(rejected.getStatus()).isEqualTo(400);
    assertThat(rejected.getCode()).isEqualTo("payload-too-large");
    ArgumentCaptor<RemoveObjectArgs> removeCaptor = ArgumentCaptor.forClass(RemoveObjectArgs.class);
    verify(minioClient).removeObject(removeCaptor.capture());
    assertThat(removeCaptor.getValue().object())
        .isEqualTo("media/pending/" + MEDIA_ID + ".dat");
    assertThat(attachment.getStatus()).isEqualTo(Status.PENDING);
    verify(attachments, never()).save(any());
    assertThat(counter("media.oversize.refused")).isEqualTo(1.0);
    assertThat(counter("media.urls.confirmed")).isZero();
  }

  @Test
  void confirmUploadActualBytesOverCapIsRefusedEvenAtMaxDeclared() throws Exception {
    MediaAttachment attachment = pendingAttachment(MEDIA_ID, MAX_BYTES);
    when(attachments.findByMediaId(MEDIA_ID)).thenReturn(Optional.of(attachment));
    when(minioClient.statObject(any())).thenReturn(statResponse(MAX_BYTES + 1));

    RequestRejectedException rejected =
        expectRejected(() -> service.confirmUpload(MEDIA_ID, USER_ID));

    assertThat(rejected.getStatus()).isEqualTo(400);
    assertThat(rejected.getCode()).isEqualTo("payload-too-large");
    verify(minioClient).removeObject(any());
    verify(attachments, never()).save(any());
  }

  @Test
  void confirmUploadStorageUnavailableReturns503AndKeepsPending() throws Exception {
    MediaAttachment attachment = pendingAttachment(MEDIA_ID, 1024L);
    when(attachments.findByMediaId(MEDIA_ID)).thenReturn(Optional.of(attachment));
    when(minioClient.statObject(any())).thenThrow(new IOException("minio down"));

    RequestRejectedException rejected =
        expectRejected(() -> service.confirmUpload(MEDIA_ID, USER_ID));

    assertThat(rejected.getStatus()).isEqualTo(503);
    assertThat(rejected.getCode()).isEqualTo("service-unavailable");
    assertThat(attachment.getStatus()).isEqualTo(Status.PENDING);
    verify(attachments, never()).save(any());
  }

  @Test
  void generateDownloadUrlIssuesGetUrlForParticipant() throws Exception {
    MediaAttachment attachment = confirmedAttachment(MEDIA_ID, 2048L);
    when(attachments.findByMediaId(MEDIA_ID)).thenReturn(Optional.of(attachment));
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(minioClient.statObject(any())).thenReturn(statResponse(2048L));
    when(minioClient.getPresignedObjectUrl(any())).thenReturn(PRESIGNED_GET);
    PresignedUrl expired = new PresignedUrl();
    expired.setExpiresAt(Instant.now().minusSeconds(1));
    when(presignedUrls.findTopByMediaIdAndOperationOrderByCreatedAtDesc(
            MEDIA_ID, Operation.DOWNLOAD))
        .thenReturn(Optional.of(expired));
    Instant before = Instant.now();

    MediaDownloadResponse response = service.generateDownloadUrl(MEDIA_ID, USER_ID);

    assertThat(response.getPresignedUrl()).isEqualTo(PRESIGNED_GET);
    assertThat(response.getTtlSeconds()).isEqualTo(DOWNLOAD_TTL);
    Instant after = Instant.now();

    ArgumentCaptor<GetPresignedObjectUrlArgs> presignCaptor =
        ArgumentCaptor.forClass(GetPresignedObjectUrlArgs.class);
    verify(minioClient).getPresignedObjectUrl(presignCaptor.capture());
    assertThat(presignCaptor.getValue().method()).isEqualTo(Method.GET);
    assertThat(presignCaptor.getValue().bucket()).isEqualTo(BUCKET);
    assertThat(presignCaptor.getValue().object()).isEqualTo("media/" + MEDIA_ID + ".dat");
    assertThat(presignCaptor.getValue().expiry()).isEqualTo((int) DOWNLOAD_TTL);

    ArgumentCaptor<PresignedUrl> urlCaptor = ArgumentCaptor.forClass(PresignedUrl.class);
    verify(presignedUrls).save(urlCaptor.capture());
    PresignedUrl saved = urlCaptor.getValue();
    assertThat(saved.getMediaId()).isEqualTo(MEDIA_ID);
    assertThat(saved.getOperation()).isEqualTo(Operation.DOWNLOAD);
    assertThat(saved.getBlobKey()).isEqualTo("media/" + MEDIA_ID + ".dat");
    assertThat(saved.getUrl()).isEqualTo(PRESIGNED_GET);
    assertThat(saved.getScope()).isEqualTo("single-use");
    assertThat(saved.getExpiresAt())
        .isBetween(before.plusSeconds(DOWNLOAD_TTL), after.plusSeconds(DOWNLOAD_TTL));

    assertThat(counter("media.downloads.issued")).isEqualTo(1.0);
    assertThat(counter("media.downloads.served")).isEqualTo(1.0);
    assertThat(counter("media.expired.url.failures")).isEqualTo(1.0);
  }

  @Test
  void generateDownloadUrlUnknownAndNonParticipantReturnIdentical404() {
    when(attachments.findByMediaId(MEDIA_ID)).thenReturn(Optional.empty());
    RequestRejectedException unknown =
        expectRejected(() -> service.generateDownloadUrl(MEDIA_ID, USER_ID));

    MediaAttachment attachment = confirmedAttachment(MEDIA_ID, 2048L);
    when(attachments.findByMediaId(MEDIA_ID)).thenReturn(Optional.of(attachment));
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, OTHER_USER_ID))
        .thenReturn(false);
    RequestRejectedException nonParticipant =
        expectRejected(() -> service.generateDownloadUrl(MEDIA_ID, OTHER_USER_ID));

    assertNotFound(unknown);
    assertNotFound(nonParticipant);
    assertThat(unknown.getStatus()).isEqualTo(nonParticipant.getStatus());
    assertThat(unknown.getCode()).isEqualTo(nonParticipant.getCode());
    assertThat(unknown.getDetail()).isEqualTo(nonParticipant.getDetail());
    verifyNoInteractions(minioClient);
    verify(presignedUrls, never()).save(any());
    assertThat(counter("media.downloads.issued")).isZero();
  }

  @Test
  void generateDownloadUrlUnconfirmedAttachmentReturns404() {
    MediaAttachment attachment = pendingAttachment(MEDIA_ID, 2048L);
    when(attachments.findByMediaId(MEDIA_ID)).thenReturn(Optional.of(attachment));

    RequestRejectedException rejected =
        expectRejected(() -> service.generateDownloadUrl(MEDIA_ID, USER_ID));

    assertNotFound(rejected);
    verifyNoInteractions(minioClient);
    verify(presignedUrls, never()).save(any());
  }

  @Test
  void generateDownloadUrlMissingBlobReturns404AndNoUrl() throws Exception {
    MediaAttachment attachment = confirmedAttachment(MEDIA_ID, 2048L);
    when(attachments.findByMediaId(MEDIA_ID)).thenReturn(Optional.of(attachment));
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(minioClient.statObject(any())).thenThrow(minioError("NoSuchKey"));

    RequestRejectedException rejected =
        expectRejected(() -> service.generateDownloadUrl(MEDIA_ID, USER_ID));

    assertNotFound(rejected);
    verify(minioClient, never()).getPresignedObjectUrl(any());
    verify(presignedUrls, never()).save(any());
    assertThat(counter("media.downloads.issued")).isZero();
  }

  @Test
  void generateDownloadUrlStorageUnavailableReturns503AndNoUrl() throws Exception {
    MediaAttachment attachment = confirmedAttachment(MEDIA_ID, 2048L);
    when(attachments.findByMediaId(MEDIA_ID)).thenReturn(Optional.of(attachment));
    when(members.existsByConversationIdAndUserId(CONVERSATION_ID, USER_ID)).thenReturn(true);
    when(minioClient.statObject(any())).thenThrow(new IOException("minio down"));

    RequestRejectedException rejected =
        expectRejected(() -> service.generateDownloadUrl(MEDIA_ID, USER_ID));

    assertThat(rejected.getStatus()).isEqualTo(503);
    assertThat(rejected.getCode()).isEqualTo("service-unavailable");
    verify(minioClient, never()).getPresignedObjectUrl(any());
    verify(presignedUrls, never()).save(any());
  }

  @Test
  void deleteBlobRemovesStorageThenPresignedUrlsThenAttachment() throws Exception {
    MediaAttachment attachment = confirmedAttachment(MEDIA_ID, 2048L);
    when(attachments.findByMediaId(MEDIA_ID)).thenReturn(Optional.of(attachment));

    service.deleteBlob(MEDIA_ID);

    ArgumentCaptor<RemoveObjectArgs> removeCaptor = ArgumentCaptor.forClass(RemoveObjectArgs.class);
    InOrder order = inOrder(minioClient, presignedUrls, attachments);
    order.verify(minioClient).removeObject(removeCaptor.capture());
    order.verify(presignedUrls).deleteByMediaId(MEDIA_ID);
    order.verify(attachments).delete(attachment);
    assertThat(removeCaptor.getValue().object()).isEqualTo("media/" + MEDIA_ID + ".dat");
    assertThat(removeCaptor.getValue().bucket()).isEqualTo(BUCKET);
  }

  @Test
  void deleteBlobIsIdempotentForUnknownMedia() {
    when(attachments.findByMediaId(MEDIA_ID)).thenReturn(Optional.empty());

    service.deleteBlob(MEDIA_ID);
    service.deleteBlob(null);

    verifyNoInteractions(minioClient);
    verifyNoInteractions(presignedUrls);
    verify(attachments, never()).delete(any());
  }

  @Test
  void deleteBlobStorageFailureKeepsMetadataForRetry() throws Exception {
    MediaAttachment attachment = confirmedAttachment(MEDIA_ID, 2048L);
    when(attachments.findByMediaId(MEDIA_ID)).thenReturn(Optional.of(attachment));
    doThrow(new IOException("minio down")).when(minioClient).removeObject(any());

    RequestRejectedException rejected = expectRejected(() -> service.deleteBlob(MEDIA_ID));

    assertThat(rejected.getStatus()).isEqualTo(503);
    assertThat(rejected.getCode()).isEqualTo("service-unavailable");
    verify(presignedUrls, never()).deleteByMediaId(any());
    verify(attachments, never()).delete(any());
  }

  @Test
  void deleteBlobUnexpectedStorageErrorReturns503AndKeepsMetadata() throws Exception {
    MediaAttachment attachment = confirmedAttachment(MEDIA_ID, 2048L);
    when(attachments.findByMediaId(MEDIA_ID)).thenReturn(Optional.of(attachment));
    doThrow(minioError("AccessDenied")).when(minioClient).removeObject(any());

    RequestRejectedException rejected = expectRejected(() -> service.deleteBlob(MEDIA_ID));

    assertThat(rejected.getStatus()).isEqualTo(503);
    assertThat(rejected.getCode()).isEqualTo("service-unavailable");
    verify(presignedUrls, never()).deleteByMediaId(any());
    verify(attachments, never()).delete(any());
  }

  @Test
  void deleteBlobMissingObjectIsTreatedAsAlreadyDeleted() throws Exception {
    MediaAttachment attachment = confirmedAttachment(MEDIA_ID, 2048L);
    when(attachments.findByMediaId(MEDIA_ID)).thenReturn(Optional.of(attachment));
    doThrow(minioError("NoSuchKey")).when(minioClient).removeObject(any());

    service.deleteBlob(MEDIA_ID);

    verify(presignedUrls).deleteByMediaId(MEDIA_ID);
    verify(attachments).delete(attachment);
  }

  @Test
  void deleteBlobSecondCallIsNoOp() throws Exception {
    MediaAttachment attachment = confirmedAttachment(MEDIA_ID, 2048L);
    when(attachments.findByMediaId(MEDIA_ID))
        .thenReturn(Optional.of(attachment), Optional.empty());

    service.deleteBlob(MEDIA_ID);
    service.deleteBlob(MEDIA_ID);

    verify(minioClient, times(1)).removeObject(any());
    verify(presignedUrls, times(1)).deleteByMediaId(MEDIA_ID);
    verify(attachments, times(1)).delete(attachment);
  }

  @Test
  void getConfirmedMediaReturnsMetadataOnlyForConfirmedAttachment() {
    MediaAttachment attachment = confirmedAttachment(MEDIA_ID, 2048L);
    when(attachments.findByMediaId(MEDIA_ID)).thenReturn(Optional.of(attachment));

    InternalMediaResponse response = service.getConfirmedMedia(MEDIA_ID);

    assertThat(response.getMediaId()).isEqualTo(MEDIA_ID);
    assertThat(response.getConversationId()).isEqualTo(CONVERSATION_ID);
    assertThat(response.getUploaderId()).isEqualTo(USER_ID);
    assertThat(response.getSizeBytes()).isEqualTo(2048L);
    assertThat(response.getStatus()).isEqualTo("CONFIRMED");
  }

  @Test
  void getConfirmedMediaRejectsUnknownAndUnconfirmed() {
    when(attachments.findByMediaId(MEDIA_ID)).thenReturn(Optional.empty());
    assertNotFound(expectRejected(() -> service.getConfirmedMedia(MEDIA_ID)));

    MediaAttachment pending = pendingAttachment(MEDIA_ID, 2048L);
    when(attachments.findByMediaId(MEDIA_ID)).thenReturn(Optional.of(pending));
    assertNotFound(expectRejected(() -> service.getConfirmedMedia(MEDIA_ID)));
  }

  @Test
  void abandonedUploadGaugeReadsPendingAttachmentsOlderThanUploadTtl() {
    when(attachments.countByStatusAndCreatedAtBefore(any(), any())).thenReturn(3L);

    assertThat(
            registry
                .get("media.abandoned.upload.gc.count")
                .gauge()
                .value())
        .isEqualTo(3.0);
    verify(attachments)
        .countByStatusAndCreatedAtBefore(
            org.mockito.ArgumentMatchers.eq(Status.PENDING), any(Instant.class));
  }

  private double counter(String name) {
    return registry.get(name).counter().count();
  }

  private static MediaUploadRequest uploadRequest(long sizeBytes) {
    MediaUploadRequest request = new MediaUploadRequest();
    request.setConversationId(CONVERSATION_ID);
    request.setSizeBytes(sizeBytes);
    return request;
  }

  private static MediaAttachment pendingAttachment(UUID mediaId, long sizeBytes) {
    MediaAttachment attachment = new MediaAttachment();
    attachment.setMediaId(mediaId);
    attachment.setConversationId(CONVERSATION_ID);
    attachment.setUploaderId(USER_ID);
    attachment.setSizeBytes(sizeBytes);
    attachment.setCiphertextRef("media/pending/" + mediaId + ".dat");
    attachment.setStatus(Status.PENDING);
    attachment.setCreatedAt(Instant.now());
    return attachment;
  }

  private static MediaAttachment confirmedAttachment(UUID mediaId, long sizeBytes) {
    MediaAttachment attachment = pendingAttachment(mediaId, sizeBytes);
    attachment.setCiphertextRef("media/" + mediaId + ".dat");
    attachment.setStatus(Status.CONFIRMED);
    attachment.setConfirmedAt(Instant.now());
    return attachment;
  }

  private static StatObjectResponse statResponse(long size) {
    okhttp3.Headers headers =
        new okhttp3.Headers.Builder()
            .add("Content-Length", Long.toString(size))
            .add("Last-Modified", "Wed, 21 Oct 2015 07:28:00 GMT")
            .build();
    return new StatObjectResponse(headers, BUCKET, "us-east-1", "media/key.dat");
  }

  private static ErrorResponseException minioError(String code) {
    ErrorResponse error =
        new ErrorResponse(
            code,
            "object storage error",
            BUCKET,
            "media/key.dat",
            "/" + BUCKET + "/media/key.dat",
            "req-1",
            "host-1");
    return new ErrorResponseException(error, null, null);
  }

  private static void assertNotFound(RequestRejectedException rejected) {
    assertThat(rejected.getStatus()).isEqualTo(404);
    assertThat(rejected.getCode()).isEqualTo("not-found");
    assertThat(rejected.getDetail()).isEqualTo("Unknown media");
  }

  private static RequestRejectedException expectRejected(ThrowingCallable action) {
    RequestRejectedException rejected =
        catchThrowableOfType(action, RequestRejectedException.class);
    assertThat(rejected).isNotNull();
    return rejected;
  }
}
