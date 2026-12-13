package io.phoenixseal.contracts.message;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.time.Instant;
import java.util.UUID;
import lombok.Data;

/** Response for a device receipt. */
@Data
@JsonPropertyOrder({
  "id",
  "deviceId",
  "conversationId",
  "messageSeq",
  "status",
  "clientMessageId",
  "receivedAt",
  "updatedAt"
})
public class ReceiptResponse {

  private UUID id;
  private UUID deviceId;
  private UUID conversationId;
  private Long messageSeq;
  private String status;
  private String clientMessageId;
  private Instant receivedAt;
  private Instant updatedAt;
}
