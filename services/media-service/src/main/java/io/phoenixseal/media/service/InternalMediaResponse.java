package io.phoenixseal.media.service;

import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Internal metadata view for a confirmed media attachment, consumed by message-service when it
 * validates a message's {@code mediaId} reference.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class InternalMediaResponse {

  private UUID mediaId;

  private UUID conversationId;

  private UUID uploaderId;

  private long sizeBytes;

  private String status;
}
