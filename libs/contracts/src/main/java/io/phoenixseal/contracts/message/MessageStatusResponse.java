package io.phoenixseal.contracts.message;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.util.List;
import java.util.UUID;
import lombok.Data;

/** Response for per-recipient message status. */
@Data
@JsonPropertyOrder({"conversationId", "messageSeq", "recipients"})
public class MessageStatusResponse {

  private UUID conversationId;
  private Long messageSeq;
  private List<RecipientStatus> recipients;

  /**
   * Status for a single recipient.
   */
  @Data
  @JsonPropertyOrder({"userId", "userStatus", "deviceStatuses"})
  public static class RecipientStatus {
    private UUID userId;
    private String userStatus;
    private List<DeviceStatus> deviceStatuses;
  }

  /**
   * Status for a single device.
   */
  @Data
  @JsonPropertyOrder({"deviceId", "status"})
  public static class DeviceStatus {
    private UUID deviceId;
    private String status;
  }
}
