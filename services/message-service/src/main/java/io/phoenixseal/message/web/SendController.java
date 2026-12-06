package io.phoenixseal.message.web;

import io.phoenixseal.common.CorrelationIdHolder;
import io.phoenixseal.common.web.RequestRejectedException;
import io.phoenixseal.contracts.message.SendMessageRequest;
import io.phoenixseal.contracts.message.SendMessageResponse;
import io.phoenixseal.contracts.problem.ProblemField;
import io.phoenixseal.message.service.SendResult;
import io.phoenixseal.message.service.SendService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** HTTP surface for sending a message (ADR-0002 &#167;2.1). */
@RestController
public class SendController {

  private static final int MAX_BODY_BYTES = 4_194_304;

  private final SendService sendService;

  /** Wires the controller to the send service. */
  public SendController(SendService sendService) {
    this.sendService = sendService;
  }

  /** Returns 201 for a new message and 200 for an identical replay. */
  @PostMapping("/api/v1/messages")
  public ResponseEntity<SendMessageResponse> send(
      @RequestBody SendMessageRequest request,
      @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
      HttpServletRequest httpRequest) {
    long contentLength = httpRequest.getContentLengthLong();
    if (contentLength > 0 && contentLength > MAX_BODY_BYTES) {
      throw new RequestRejectedException(
          413, "payload-too-large", "body exceeds 4194304 bytes", null);
    }
    UUID sub = claimedId(httpRequest, "phoenixseal.sub");
    UUID deviceId = claimedId(httpRequest, "phoenixseal.device");
    if (sub == null || deviceId == null) {
      throw new RequestRejectedException(401, "unauthorized", "missing bearer token", null);
    }

    if (idempotencyKey != null && !idempotencyKey.equals(request.getClientMessageId())) {
      throw new RequestRejectedException(
          400,
          "validation-failed",
          "Idempotency-Key header must equal clientMessageId",
          List.of(
              field(
                  "/clientMessageId",
                  "invalid-format",
                  "Idempotency-Key header must equal clientMessageId")));
    }

    SendResult result = sendService.send(request, sub, deviceId, CorrelationIdHolder.get());

    SendMessageResponse response = new SendMessageResponse();
    response.setMessageId(result.messageId());
    response.setConversationId(result.conversationId());
    response.setSeq(result.seq());
    response.setClientMessageId(result.clientMessageId());
    response.setContentType(result.contentType());
    response.setCreatedAt(SendService.format(result.createdAt()));

    return result.created()
        ? ResponseEntity.status(201).body(response)
        : ResponseEntity.ok().body(response);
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
