package io.phoenixseal.contracts.event;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Data;

/**
 * Payload for fanout.resumed.v1 events.
 * Emitted when fanout resumes processing from a checkpoint.
 */
@Data
@JsonPropertyOrder({
    "conversationId",
    "messageSeq",
    "lastProcessedDeviceId",
    "resumedAt"
})
public class FanoutResumedV1 {
  private String conversationId;
  private Long messageSeq;
  private String lastProcessedDeviceId;
  private String resumedAt;
}