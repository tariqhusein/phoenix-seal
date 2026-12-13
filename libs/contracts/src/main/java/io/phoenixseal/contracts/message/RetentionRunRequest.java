package io.phoenixseal.contracts.message;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.util.UUID;
import lombok.Data;

/** Request to run retention deletion. A null {@code conversationId} runs every conversation. */
@Data
@JsonPropertyOrder({"conversationId"})
public class RetentionRunRequest {

  private UUID conversationId;
}
