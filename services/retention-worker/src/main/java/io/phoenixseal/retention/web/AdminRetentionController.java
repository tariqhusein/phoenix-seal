package io.phoenixseal.retention.web;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import io.phoenixseal.contracts.message.RetentionRunRequest;
import io.phoenixseal.retention.service.RetentionRunManager;
import java.util.UUID;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Ops trigger for an immediate retention run. Incident response only, never client-facing. */
@RestController
@RequestMapping("/admin/retention")
@RequiredArgsConstructor
public class AdminRetentionController {

  private final RetentionRunManager runManager;

  /**
   * Starts a retention run asynchronously for one conversation, or for every conversation when
   * the request carries no conversation ID.
   *
   * @param request the scoped run request; an absent body means every conversation
   * @return 202 with the run ID assigned to the asynchronous run
   */
  @PostMapping(value = "/run", consumes = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<RunAcceptedResponse> run(
      @RequestBody(required = false) RetentionRunRequest request) {
    UUID conversationId = request == null ? null : request.getConversationId();
    String runId = runManager.submitRun(conversationId, "manual");
    RunAcceptedResponse response = new RunAcceptedResponse();
    response.setRunId(runId);
    response.setConversationId(conversationId);
    response.setStatus("ACCEPTED");
    return ResponseEntity.status(HttpStatus.ACCEPTED).body(response);
  }

  /** Acceptance body for a submitted retention run. */
  @Data
  @JsonPropertyOrder({"runId", "conversationId", "status"})
  public static class RunAcceptedResponse {

    private String runId;

    private UUID conversationId;

    private String status;
  }
}
