package io.phoenixseal.message.web;

import io.phoenixseal.common.web.RequestRejectedException;
import io.phoenixseal.contracts.message.MessagePage;
import io.phoenixseal.contracts.problem.ProblemField;
import io.phoenixseal.message.service.HistoryService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** HTTP surface for reading conversation history. */
@RestController
public class HistoryController {

  private final HistoryService historyService;

  /** Wires the controller to the history service. */
  public HistoryController(HistoryService historyService) {
    this.historyService = historyService;
  }

  /** Validates the cursor and wait parameters and returns the requested page. */
  @GetMapping("/api/v1/conversations/{conversationId}/messages")
  public MessagePage history(
      @PathVariable UUID conversationId,
      @RequestParam(required = false) Integer beforeSeq,
      @RequestParam(required = false) Integer afterSeq,
      @RequestParam(required = false) Integer wait,
      @RequestParam(defaultValue = "50") Integer limit,
      HttpServletRequest httpRequest) {
    UUID sub = claimedId(httpRequest, "phoenixseal.sub");
    UUID deviceId = claimedId(httpRequest, "phoenixseal.device");
    if (sub == null || deviceId == null) {
      throw new RequestRejectedException(401, "unauthorized", "missing bearer token", null);
    }

    List<ProblemField> errors = new ArrayList<>();
    if (beforeSeq != null && beforeSeq < 1) {
      errors.add(field("?beforeSeq", "invalid-format", "must be at least 1"));
    }
    if (afterSeq != null && afterSeq < 0) {
      errors.add(field("?afterSeq", "invalid-format", "must be at least 0"));
    }
    if (beforeSeq != null && afterSeq != null) {
      errors.add(
          field("?beforeSeq", "invalid-format", "beforeSeq and afterSeq are mutually exclusive"));
    }
    if (wait != null) {
      if (afterSeq == null) {
        errors.add(field("?wait", "invalid-format", "wait requires afterSeq"));
      } else if (wait < 0 || wait > 30) {
        errors.add(field("?wait", "invalid-format", "must be between 0 and 30 seconds"));
      }
    }
    if (limit == null || limit < 1 || limit > 100) {
      errors.add(field("?limit", "invalid-format", "must be between 1 and 100"));
    }
    if (!errors.isEmpty()) {
      throw new RequestRejectedException(
          400, "validation-failed", "The request is not acceptable", errors);
    }

    return historyService.history(conversationId, sub, deviceId, beforeSeq, afterSeq, wait, limit);
  }

  private static UUID claimedId(HttpServletRequest request, String attribute) {
    Object value = request.getAttribute(attribute);
    if (value == null) {
      return null;
    }
    try {
      return UUID.fromString(String.valueOf(value));
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  private static ProblemField field(String pointer, String code, String detail) {
    ProblemField f = new ProblemField();
    f.setPointer(pointer);
    f.setCode(code);
    f.setDetail(detail);
    return f;
  }
}
