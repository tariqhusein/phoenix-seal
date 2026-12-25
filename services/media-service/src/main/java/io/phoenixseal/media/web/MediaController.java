package io.phoenixseal.media.web;

import io.phoenixseal.common.web.RequestRejectedException;
import io.phoenixseal.contracts.problem.ProblemField;
import io.phoenixseal.media.service.MediaConfirmationResponse;
import io.phoenixseal.media.service.MediaDownloadResponse;
import io.phoenixseal.media.service.MediaService;
import io.phoenixseal.media.service.MediaUploadRequest;
import io.phoenixseal.media.service.MediaUploadResponse;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public REST endpoints for media presigned URLs. Requests arrive through the gateway, which
 * supplies the authenticated caller's {@code X-User-Id} and {@code X-Device-Id} headers.
 */
@RestController
@RequestMapping("/api/v1/media")
public class MediaController {

  private final MediaService mediaService;

  /**
   * Wires the controller to the media service.
   *
   * @param mediaService the media service handling presigned URL generation and confirmation
   */
  public MediaController(MediaService mediaService) {
    this.mediaService = mediaService;
  }

  /**
   * Requests a presigned PUT URL for a new media blob.
   *
   * @param userId the authenticated uploader user id from {@code X-User-Id}
   * @param request the upload request (conversation id and declared size)
   * @return 201 with the media id and signed PUT URL
   */
  @PostMapping("/upload")
  public ResponseEntity<MediaUploadResponse> upload(
      @RequestHeader(value = "X-User-Id", required = false) UUID userId,
      @RequestBody MediaUploadRequest request) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(mediaService.generateUploadUrl(request, userId));
  }

  /**
   * Confirms an upload after the client has stored the ciphertext blob in storage.
   *
   * @param mediaId the media attachment id
   * @param userId the authenticated caller user id from {@code X-User-Id}
   * @return the confirmation outcome
   */
  @PostMapping("/{mediaId}/confirm")
  public ResponseEntity<MediaConfirmationResponse> confirm(
      @PathVariable UUID mediaId,
      @RequestHeader(value = "X-User-Id", required = false) UUID userId) {
    return ResponseEntity.ok(mediaService.confirmUpload(mediaId, requireUserId(userId)));
  }

  /**
   * Requests a presigned GET URL for a confirmed media attachment.
   *
   * @param mediaId the media attachment id
   * @param userId the authenticated caller user id from {@code X-User-Id}
   * @return the signed GET URL and TTL
   */
  @GetMapping("/{mediaId}")
  public ResponseEntity<MediaDownloadResponse> download(
      @PathVariable UUID mediaId,
      @RequestHeader(value = "X-User-Id", required = false) UUID userId) {
    return ResponseEntity.ok(mediaService.generateDownloadUrl(mediaId, requireUserId(userId)));
  }

  private static UUID requireUserId(UUID userId) {
    if (userId == null) {
      throw new RequestRejectedException(
          400,
          "validation-failed",
          "X-User-Id header is required",
          List.of(field("/header/X-User-Id", "required", "required")));
    }
    return userId;
  }

  private static ProblemField field(String pointer, String code, String detail) {
    ProblemField field = new ProblemField();
    field.setPointer(pointer);
    field.setCode(code);
    field.setDetail(detail);
    return field;
  }
}
