package io.phoenixseal.media.service;

import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Response for {@code POST /api/v1/media/upload}: mediaId plus the signed PUT URL. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MediaUploadResponse {

  private UUID mediaId;

  private String presignedUrl;

  private long ttlSeconds;
}
