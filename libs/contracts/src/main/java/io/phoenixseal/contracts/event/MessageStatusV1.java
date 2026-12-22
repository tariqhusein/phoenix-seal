package io.phoenixseal.contracts.event;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.util.List;
import lombok.Data;

/** {@code message.status.v1} payload. Emitted when a user's derived message status changes. */
@Data
@JsonPropertyOrder({
  "userId",
  "triggeringDeviceId",
  "conversationId",
  "messageSeq",
  "previousStatus",
  "newStatus",
  "deviceStatuses"
})
public class MessageStatusV1 {

  private String userId;
  private String triggeringDeviceId;
  private String conversationId;
  private Long messageSeq;
  private String previousStatus;
  private String newStatus;
  private List<DeviceStatus> deviceStatuses;

  /** Per-device status snapshot at time of user status transition. */
  @Data
  public static class DeviceStatus {
    private String deviceId;
    private String status;
  }
}
