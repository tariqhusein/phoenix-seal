package io.phoenixseal.message.web;

import io.phoenixseal.common.web.RequestRejectedException;
import io.phoenixseal.contracts.message.RetentionRunRequest;
import io.phoenixseal.contracts.message.RetentionRunResult;
import io.phoenixseal.contracts.problem.ProblemField;
import io.phoenixseal.message.service.RetentionService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal retention trigger for the retention worker. Lives outside {@code /api/v1/**} so the
 * shared-secret JWT filter ignores it and it is never routed through the gateway; callers are
 * trusted services on the internal network only.
 */
@RestController
@RequestMapping("/internal/retention")
@RequiredArgsConstructor
public class InternalRetentionController {

  private static final Logger log = LoggerFactory.getLogger(InternalRetentionController.class);

  private final RetentionService retentionService;

  /**
   * Runs retention deletion synchronously for one conversation, or for all conversations when
   * the request carries no conversation ID.
   *
   * @param request the scoped run request; an absent body means every conversation
   * @param requester the calling service name, used for audit logging only
   * @param correlationId optional correlation ID carried on deletion events
   * @return deleted and failed counts for the run
   */
  @PostMapping("/run")
  public ResponseEntity<RetentionRunResult> run(
      @RequestBody(required = false) RetentionRunRequest request,
      @RequestHeader(value = "X-Internal-Requester", required = false) String requester,
      @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {
    if (requester == null || requester.isBlank()) {
      throw new RequestRejectedException(
          400,
          "validation-failed",
          "X-Internal-Requester header is required",
          List.of(field("/header/X-Internal-Requester", "required", "required")));
    }
    java.util.UUID conversationId = request == null ? null : request.getConversationId();
    log.info(
        "Internal retention run scope={}",
        conversationId == null ? "all" : conversationId);
    RetentionRunResult result = retentionService.run(conversationId, correlationId);
    return ResponseEntity.ok(result);
  }

  private static ProblemField field(String pointer, String code, String detail) {
    ProblemField field = new ProblemField();
    field.setPointer(pointer);
    field.setCode(code);
    field.setDetail(detail);
    return field;
  }
}
