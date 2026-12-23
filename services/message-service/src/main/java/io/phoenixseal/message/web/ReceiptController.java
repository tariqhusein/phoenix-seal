package io.phoenixseal.message.web;

import io.phoenixseal.common.web.RequestRejectedException;
import io.phoenixseal.contracts.message.MessageStatusResponse;
import io.phoenixseal.contracts.message.ReceiptRequest;
import io.phoenixseal.contracts.message.ReceiptResponse;
import io.phoenixseal.message.domain.Receipt;
import io.phoenixseal.message.service.ReceiptService;
import io.phoenixseal.message.service.ReceiptService.ReceiptResult;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Controller for device receipts and message status. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ReceiptController {

  private final ReceiptService receiptService;

  /**
   * Posts a device receipt for a message.
   *
   * @param request the receipt request
   * @param userId the caller's user ID from JWT
   * @param deviceId the caller's device ID from JWT
   * @param correlationId optional correlation ID
   * @return the receipt (201 Created for new, 200 OK for idempotent replay)
   */
  @PostMapping("/receipts")
  public ResponseEntity<ReceiptResponse> postReceipt(
      @RequestBody ReceiptRequest request,
      @RequestHeader("X-User-Id") UUID userId,
      @RequestHeader(value = "X-Device-Id", required = false) UUID deviceId,
      @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {

    if (deviceId == null) {
      throw new RequestRejectedException(
          400, "validation-failed", "X-Device-Id is required", null);
    }

    // Validate request
    if (request.getConversationId() == null) {
      throw new RequestRejectedException(
          400, "validation-failed", "conversationId is required", null);
    }
    if (request.getMessageSeq() == null) {
      throw new RequestRejectedException(
          400, "validation-failed", "messageSeq is required", null);
    }
    if (request.getStatus() == null) {
      throw new RequestRejectedException(
          400, "validation-failed", "status is required", null);
    }
    if (request.getClientMessageId() == null || request.getClientMessageId().isBlank()) {
      throw new RequestRejectedException(
          400, "validation-failed", "clientMessageId is required", null);
    }

    Receipt.ReceiptStatus status;
    try {
      status = Receipt.ReceiptStatus.valueOf(request.getStatus().toUpperCase());
    } catch (IllegalArgumentException e) {
      throw new RequestRejectedException(
          400, "invalid-receipt-status", "Status must be DELIVERED or READ", null);
    }

    ReceiptResult result = receiptService.postReceipt(
        deviceId,
        request.getConversationId(),
        request.getMessageSeq(),
        status,
        request.getClientMessageId(),
        userId,
        correlationId);

    ReceiptResponse response = toResponse(result.getReceipt());
    HttpStatus httpStatus = result.isCreated() ? HttpStatus.CREATED : HttpStatus.OK;
    return ResponseEntity.status(httpStatus).body(response);
  }

  /**
   * Gets the per-recipient status for a message (sender only).
   *
   * @param conversationId the conversation ID
   * @param seq the message sequence number
   * @param userId the caller's user ID from JWT
   * @param correlationId optional correlation ID
   * @return per-recipient status
   */
  @GetMapping("/messages/{conversationId}/{seq}/status")
  public ResponseEntity<MessageStatusResponse> getMessageStatus(
      @PathVariable UUID conversationId,
      @PathVariable Long seq,
      @RequestHeader("X-User-Id") UUID userId,
      @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {

    io.phoenixseal.contracts.message.MessageStatusResponse response =
        receiptService.getMessageStatus(conversationId, seq, userId);
    return ResponseEntity.ok(response);
  }

  private ReceiptResponse toResponse(Receipt receipt) {
    ReceiptResponse response = new ReceiptResponse();
    response.setId(receipt.getId());
    response.setDeviceId(receipt.getDeviceId());
    response.setConversationId(receipt.getConversationId());
    response.setMessageSeq(receipt.getMessageSeq());
    response.setStatus(receipt.getStatus().name());
    response.setClientMessageId(receipt.getClientMessageId());
    response.setReceivedAt(receipt.getReceivedAt());
    response.setUpdatedAt(receipt.getUpdatedAt());
    return response;
  }
}
