package io.phoenixseal.contracts.message;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.util.UUID;
import lombok.Data;

/**
 * POST /api/v1/messages success response, identical for 201 create and 200 replay (ADR-0002
 * &#167;2.2).
 */
@Data
@JsonPropertyOrder({
  "messageId",
  "conversationId",
  "seq",
  "clientMessageId",
  "contentType",
  "createdAt"
})
public class SendMessageResponse {

  private UUID messageId;

  private UUID conversationId;

  private Long seq;

  private String clientMessageId;

  private String contentType;

  @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
  private String createdAt;
}
