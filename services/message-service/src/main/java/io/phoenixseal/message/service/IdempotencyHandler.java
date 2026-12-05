package io.phoenixseal.message.service;

import io.phoenixseal.common.web.RequestRejectedException;
import io.phoenixseal.message.domain.Message;
import io.phoenixseal.message.repository.MessageRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Resolves a replay or conflict after the send transaction hit the idempotency unique index. */
@Service
public class IdempotencyHandler {

  private final MessageRepository messages;

  /** Wires the handler to the message store. */
  public IdempotencyHandler(MessageRepository messages) {
    this.messages = messages;
  }

  /**
   * Reads the existing row for the idempotency key in its own transaction (the send transaction has
   * already been rolled back, returning the allocated seq). Identical canonical body replays with
   * 200; a different body conflicts with 409.
   */
  @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
  public SendResult replayOrConflict(
      UUID senderDeviceId, String clientMessageId, String requestHash) {
    Optional<Message> existing =
        messages.findBySenderDeviceIdAndClientMessageId(senderDeviceId, clientMessageId);
    if (existing.isPresent() && requestHash.equals(existing.get().getRequestHash())) {
      Message message = existing.get();
      return new SendResult(
          message.getMessageId(),
          message.getConversationId(),
          message.getSeq(),
          message.getClientMessageId(),
          message.getContentType(),
          message.getCreatedAt(),
          false);
    }
    throw new RequestRejectedException(
        409,
        "idempotency-conflict",
        "clientMessageId was first used with a different message body",
        List.of());
  }
}
