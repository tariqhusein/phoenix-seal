package io.phoenixseal.media.service;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Response for download presigned URL generation. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MediaDownloadResponse {

  private String presignedUrl;

  private long ttlSeconds;
}
