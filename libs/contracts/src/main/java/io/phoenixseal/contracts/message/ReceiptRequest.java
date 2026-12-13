package io.phoenixseal.contracts.message;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** Request to post a device receipt. */
@Data
@JsonPropertyOrder({"conversationId", "messageSeq", "status", "clientMessageId"})
public class ReceiptRequest {

  @NotNull
  private java.util.UUID conversationId;

  @NotNull
  private Long messageSeq;

  @NotBlank
  private String status; // DELIVERED or READ

  @NotBlank
  private String clientMessageId;
}
