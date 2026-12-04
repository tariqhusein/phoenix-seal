package io.phoenixseal.message.service;

import java.time.Instant;
import java.util.UUID;

public record SendResult(UUID messageId, UUID conversationId, Long seq, String clientMessageId,
                         String contentType, Instant createdAt, boolean created) {
}
