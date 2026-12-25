package io.phoenixseal.contracts.event;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.util.List;
import lombok.Data;

/** {@code message.created.v1} payload (ADR-0002 &#167;8.3). No ciphertext or keyMetadata. */
@Data
@JsonPropertyOrder({
  "messageId",
  "seq",
  "senderUserId",
  "senderDeviceId",
  "clientMessageId",
  "contentType",
  "createdAt",
  "recipientDeviceIds",
  "mediaId"
})
public class MessageCreatedV1 {

  private String messageId;

  private Long seq;

  private String senderUserId;

  private String senderDeviceId;

  private String clientMessageId;

  private String contentType;

  private String createdAt;

  private List<String> recipientDeviceIds;

  /** Optional mediaId when the message references a registered media attachment. */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  private String mediaId;
}
