package io.phoenixseal.contracts.message;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.util.UUID;
import lombok.Data;

/**
 * One message within a history page. {@code envelope} is the caller device's entry only (ADR-0002
 * &#167;5).
 */
@Data
@JsonPropertyOrder({
  "messageId",
  "seq",
  "senderUserId",
  "senderDeviceId",
  "clientMessageId",
  "contentType",
  "createdAt",
  "envelope",
  "mediaId"
})
public class MessageView {

  private UUID messageId;

  private Long seq;

  private UUID senderUserId;

  private UUID senderDeviceId;

  private String clientMessageId;

  private String contentType;

  @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss.SSSSSS'Z'")
  private String createdAt;

  @JsonInclude(JsonInclude.Include.NON_NULL)
  private UUID mediaId;

  private EnvelopeView envelope;
}
