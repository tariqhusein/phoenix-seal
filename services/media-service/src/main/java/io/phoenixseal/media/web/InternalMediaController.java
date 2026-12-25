package io.phoenixseal.media.web;

import io.phoenixseal.common.web.RequestRejectedException;
import io.phoenixseal.contracts.problem.ProblemField;
import io.phoenixseal.media.service.InternalMediaResponse;
import io.phoenixseal.media.service.MediaService;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal endpoints for trusted services on the internal network: confirmed media lookup for
 * message send validation and idempotent blob/metadata deletion. Never routed through the gateway.
 */
@RestController
@RequestMapping("/internal/media")
@RequiredArgsConstructor
public class InternalMediaController {

  private final MediaService mediaService;

  /**
   * Returns metadata for a confirmed media attachment.
   *
   * @param mediaId the media attachment id
   * @param requester the calling service name from {@code X-Internal-Requester}
   * @return confirmed attachment metadata
   */
  @GetMapping("/{mediaId}")
  public ResponseEntity<InternalMediaResponse> metadata(
      @PathVariable UUID mediaId,
      @RequestHeader(value = "X-Internal-Requester", required = false) String requester) {
    requireRequester(requester);
    return ResponseEntity.ok(mediaService.getConfirmedMedia(mediaId));
  }

  /**
   * Deletes a media attachment's blob and metadata idempotently.
   *
   * @param mediaId the media attachment id
   * @param requester the calling service name from {@code X-Internal-Requester}
   * @return 204 No Content
   */
  @DeleteMapping("/{mediaId}")
  public ResponseEntity<Void> delete(
      @PathVariable UUID mediaId,
      @RequestHeader(value = "X-Internal-Requester", required = false) String requester) {
    requireRequester(requester);
    mediaService.deleteBlob(mediaId);
    return ResponseEntity.noContent().build();
  }

  private static void requireRequester(String requester) {
    if (requester == null || requester.isBlank()) {
      throw new RequestRejectedException(
          400,
          "validation-failed",
          "X-Internal-Requester header is required",
          List.of(field("/header/X-Internal-Requester", "required", "required")));
    }
  }

  private static ProblemField field(String pointer, String code, String detail) {
    ProblemField field = new ProblemField();
    field.setPointer(pointer);
    field.setCode(code);
    field.setDetail(detail);
    return field;
  }
}
