package io.phoenixseal.message.service;

import java.time.Instant;
import java.util.UUID;

/** Outcome of a send: the stored identifiers, plus whether this call created the message. */
public record SendResult(
    UUID messageId,
    UUID conversationId,
    Long seq,
    String clientMessageId,
    String contentType,
    Instant createdAt,
    boolean created) {}
