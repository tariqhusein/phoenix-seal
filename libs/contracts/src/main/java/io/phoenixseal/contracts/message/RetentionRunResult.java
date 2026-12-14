package io.phoenixseal.contracts.message;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.util.UUID;
import lombok.Data;

/** Outcome of one retention run. A null {@code conversationId} means every conversation ran. */
@Data
@JsonPropertyOrder({"conversationId", "deletedCount", "failedCount"})
public class RetentionRunResult {

  private UUID conversationId;

  private long deletedCount;

  private long failedCount;
}
