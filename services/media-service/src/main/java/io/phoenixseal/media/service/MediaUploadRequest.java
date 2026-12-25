package io.phoenixseal.media.service;

import java.util.UUID;
import lombok.Data;

/**
 * Request body for {@code POST /api/v1/media/upload}.
 *
 * <p>The uploader identity comes from the authenticated {@code X-User-Id} header set by the
 * gateway, never from the request body.
 */
@Data
public class MediaUploadRequest {

  /** Conversation the media attachment will belong to. */
  private UUID conversationId;

  /** Declared ciphertext blob size in bytes (must be between 1 and the 10 MB cap). */
  private Long sizeBytes;
}
