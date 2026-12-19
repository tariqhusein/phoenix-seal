package io.phoenixseal.gateway.realtime;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.micrometer.core.instrument.MeterRegistry;
import io.phoenixseal.contracts.event.EventEnvelope;
import io.phoenixseal.contracts.event.MessageCreatedV1;
import io.phoenixseal.contracts.event.MessageDeletedV1;
import io.phoenixseal.contracts.event.MessageStatusV1;
import io.phoenixseal.contracts.event.UserPresenceV1;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Normalizes and validates incoming Kafka events for WebSocket push. Drops forbidden keys
 * (ciphertext, plaintext, privateKey, mediaBytes, etc.). Wraps raw presence events into canonical
 * envelopes.
 */
@Component
public class EventNormalizer {

  private static final Logger log = LoggerFactory.getLogger(EventNormalizer.class);

  private static final Set<String> FORBIDDEN_KEYS =
      Set.of(
          "ciphertext",
          "plaintext",
          "privatekey",
          "mediabytes",
          "private_key",
          "media_bytes",
          "secret",
          "seed",
          "encryptionkey",
          "decryptionkey",
          "keymaterial",
          "key_material");

  private final ObjectMapper objectMapper = new ObjectMapper();
  private final MeterRegistry meterRegistry;

  /** Creates an event normalizer backed by the supplied metrics registry. */
  public EventNormalizer(MeterRegistry meterRegistry) {
    this.meterRegistry = meterRegistry;
  }

  /**
   * Normalizes a Kafka record value (JSON string) into a validated EventEnvelope. Returns null if
   * the event should be dropped (validation failure, forbidden content).
   *
   * @param jsonValue the Kafka record value as JSON string
   * @return normalized EventEnvelope, or null to drop
   */
  public EventEnvelope<?> normalize(String jsonValue) {
    try {
      JsonNode root = objectMapper.readTree(jsonValue);

      // Validate required envelope fields
      if (!root.has("type") || !root.has("version") || !root.has("payload")) {
        incrementDropped("invalid_envelope_structure");
        return null;
      }

      String type = root.get("type").asText();
      int version = root.get("version").asInt();
      JsonNode payloadNode = root.get("payload");

      // Validate and sanitize payload based on type
      Object sanitizedPayload =
          switch (type) {
            case "message.created" -> sanitizeMessageCreated(payloadNode);
            case "message.status" -> sanitizeMessageStatus(payloadNode);
            case "message.deleted" -> sanitizeMessageDeleted(payloadNode);
            case "conversation.conversation.created" -> sanitizeConversationCreated(payloadNode);
            case "conversation.conversation.updated" -> sanitizeConversationUpdated(payloadNode);
            case "conversation.conversation.retention.updated" ->
                sanitizeConversationRetentionUpdated(payloadNode);
            case "conversation.participant.added" -> sanitizeParticipantAdded(payloadNode);
            case "conversation.participant.removed" -> sanitizeParticipantRemoved(payloadNode);
            case "conversation.participant.left" -> sanitizeParticipantLeft(payloadNode);
            case "conversation.record.requested" -> sanitizeRecordRequested(payloadNode);
            case "conversation.record.approved" -> sanitizeRecordApproved(payloadNode);
            case "conversation.record.declined" -> sanitizeRecordDeclined(payloadNode);
            case "conversation.record.revoked" -> sanitizeRecordRevoked(payloadNode);
            case "conversation.create.blocked" -> sanitizeCreateBlocked(payloadNode);
            case "user.presence" -> sanitizeUserPresence(payloadNode);
            default -> {
              log.debug("Unknown event type: {}", type);
              incrementDropped("unknown_type");
              yield null;
            }
          };

      if (sanitizedPayload == null) {
        return null;
      }

      // Build canonical envelope
      String eventId =
          root.has("eventId") ? root.get("eventId").asText() : UUID.randomUUID().toString();
      String occurredAt =
          root.has("occurredAt") ? root.get("occurredAt").asText() : Instant.now().toString();
      String producer = root.has("producer") ? root.get("producer").asText() : "unknown";
      String correlationId = root.has("correlationId") ? root.get("correlationId").asText() : null;
      String conversationId =
          root.has("conversationId") ? root.get("conversationId").asText() : null;

      return EventEnvelope.<Object>builder()
          .eventId(eventId)
          .type(type)
          .version(version)
          .occurredAt(occurredAt)
          .producer(producer)
          .correlationId(correlationId)
          .conversationId(conversationId)
          .payload(sanitizedPayload)
          .build();

    } catch (Exception e) {
      log.warn("Failed to normalize event: {}", e.getMessage());
      incrementDropped("parse_error");
      return null;
    }
  }

  /**
   * Converts the presence service's raw topic shape into the canonical event.
   *
   * @param jsonValue raw presence JSON
   * @return canonical presence envelope, or null when invalid
   */
  public EventEnvelope<?> normalizeRawPresence(String jsonValue) {
    try {
      JsonNode root = objectMapper.readTree(jsonValue);
      if (!root.hasNonNull("userId")
          || !root.hasNonNull("newPresence")
          || !root.hasNonNull("changedAt")) {
        incrementDropped("presence_missing_fields");
        return null;
      }
      return wrapPresenceEvent(
          root.get("userId").asText(),
          root.get("newPresence").asText(),
          Instant.parse(root.get("changedAt").asText()));
    } catch (Exception error) {
      incrementDropped("presence_parse_error");
      return null;
    }
  }

  /**
   * Wraps raw presence event into canonical envelope. Raw format: {userId, newPresence, changedAt}
   */
  public EventEnvelope<UserPresenceV1> wrapPresenceEvent(
      String userId, String newPresence, Instant changedAt) {
    String eventId =
        UUID.nameUUIDFromBytes(
                ("user.presence:" + userId + ":" + changedAt).getBytes(StandardCharsets.UTF_8))
            .toString();
    UserPresenceV1 payload = new UserPresenceV1(UUID.fromString(userId), newPresence, changedAt);

    return EventEnvelope.<UserPresenceV1>builder()
        .eventId(eventId)
        .type("user.presence")
        .version(1)
        .occurredAt(changedAt.toString())
        .producer("presence-service")
        .correlationId(null)
        .conversationId(null)
        .payload(payload)
        .build();
  }

  private Object sanitizeMessageCreated(JsonNode payload) {
    try {
      MessageCreatedV1 message = objectMapper.treeToValue(payload, MessageCreatedV1.class);
      // Validate required fields
      if (message.getMessageId() == null
          || message.getSeq() == null
          || message.getSenderUserId() == null
          || message.getSenderDeviceId() == null) {
        incrementDropped("message_created_missing_fields");
        return null;
      }
      return message;
    } catch (Exception e) {
      incrementDropped("message_created_parse_error");
      return null;
    }
  }

  private Object sanitizeMessageStatus(JsonNode payload) {
    try {
      MessageStatusV1 message = objectMapper.treeToValue(payload, MessageStatusV1.class);
      if (message.getUserId() == null
          || message.getConversationId() == null
          || message.getMessageSeq() == null) {
        incrementDropped("message_status_missing_fields");
        return null;
      }
      return message;
    } catch (Exception e) {
      incrementDropped("message_status_parse_error");
      return null;
    }
  }

  private Object sanitizeMessageDeleted(JsonNode payload) {
    try {
      MessageDeletedV1 message = objectMapper.treeToValue(payload, MessageDeletedV1.class);
      if (message.getConversationId() == null || message.getMessageSeq() == null) {
        incrementDropped("message_deleted_missing_fields");
        return null;
      }
      return message;
    } catch (Exception e) {
      incrementDropped("message_deleted_parse_error");
      return null;
    }
  }

  private Object sanitizeConversationCreated(JsonNode payload) {
    return sanitizeJsonPayload(
        payload,
        "conversation_created",
        Set.of("conversationId", "type", "participants", "createdBy"));
  }

  private Object sanitizeConversationUpdated(JsonNode payload) {
    return sanitizeJsonPayload(
        payload, "conversation_updated", Set.of("conversationId", "changedFields", "participants"));
  }

  private Object sanitizeConversationRetentionUpdated(JsonNode payload) {
    return sanitizeJsonPayload(
        payload, "conversation_retention_updated", Set.of("conversationId", "retentionPolicy"));
  }

  private Object sanitizeParticipantAdded(JsonNode payload) {
    return sanitizeJsonPayload(
        payload, "participant_added", Set.of("conversationId", "userId", "role"));
  }

  private Object sanitizeParticipantRemoved(JsonNode payload) {
    return sanitizeJsonPayload(payload, "participant_removed", Set.of("conversationId", "userId"));
  }

  private Object sanitizeParticipantLeft(JsonNode payload) {
    return sanitizeJsonPayload(payload, "participant_left", Set.of("conversationId", "userId"));
  }

  private Object sanitizeRecordRequested(JsonNode payload) {
    return sanitizeJsonPayload(
        payload, "record_requested", Set.of("conversationId", "requestId", "requesterId"));
  }

  private Object sanitizeRecordApproved(JsonNode payload) {
    return sanitizeJsonPayload(
        payload, "record_approved", Set.of("conversationId", "requestId", "approverId"));
  }

  private Object sanitizeRecordDeclined(JsonNode payload) {
    return sanitizeJsonPayload(
        payload, "record_declined", Set.of("conversationId", "requestId", "declinerId"));
  }

  private Object sanitizeRecordRevoked(JsonNode payload) {
    return sanitizeJsonPayload(payload, "record_revoked", Set.of("conversationId", "revokerId"));
  }

  private Object sanitizeCreateBlocked(JsonNode payload) {
    try {
      JsonNode blockerId = payload.get("blockerId");
      JsonNode blockedId = payload.get("blockedId");
      if (blockerId == null || blockedId == null) {
        incrementDropped("create_blocked_missing_fields");
        return null;
      }
      // Return sanitized payload with only allowed fields
      ObjectNode sanitized = objectMapper.createObjectNode();
      sanitized.set("blockerId", blockerId);
      sanitized.set("blockedId", blockedId);
      if (payload.has("conversationId")) {
        sanitized.set("conversationId", payload.get("conversationId"));
      }
      return sanitized;
    } catch (Exception e) {
      incrementDropped("create_blocked_parse_error");
      return null;
    }
  }

  private Object sanitizeUserPresence(JsonNode payload) {
    try {
      UserPresenceV1 presence = objectMapper.treeToValue(payload, UserPresenceV1.class);
      if (presence.userId() == null
          || presence.newPresence() == null
          || presence.changedAt() == null) {
        incrementDropped("user_presence_missing_fields");
        return null;
      }
      return presence;
    } catch (Exception e) {
      incrementDropped("user_presence_parse_error");
      return null;
    }
  }

  private Object sanitizeJsonPayload(JsonNode payload, String type, Set<String> requiredFields) {
    try {
      // Check required fields
      for (String field : requiredFields) {
        if (!payload.has(field)) {
          incrementDropped(type + "_missing_" + field);
          return null;
        }
      }

      // Deep sanitize: remove forbidden keys recursively
      ObjectNode sanitized = objectMapper.createObjectNode();
      payload
          .fields()
          .forEachRemaining(
              entry -> {
                if (!FORBIDDEN_KEYS.contains(entry.getKey().toLowerCase())) {
                  sanitized.set(entry.getKey(), deepSanitize(entry.getValue()));
                } else {
                  log.debug("Dropped forbidden key {} in {}", entry.getKey(), type);
                  incrementDropped("forbidden_key_" + entry.getKey().toLowerCase());
                }
              });
      return sanitized;
    } catch (Exception e) {
      incrementDropped(type + "_parse_error");
      return null;
    }
  }

  private JsonNode deepSanitize(JsonNode node) {
    if (node.isObject()) {
      ObjectNode result = objectMapper.createObjectNode();
      node.fields()
          .forEachRemaining(
              entry -> {
                if (!FORBIDDEN_KEYS.contains(entry.getKey().toLowerCase())) {
                  result.set(entry.getKey(), deepSanitize(entry.getValue()));
                }
              });
      return result;
    } else if (node.isArray()) {
      com.fasterxml.jackson.databind.node.ArrayNode result = objectMapper.createArrayNode();
      node.forEach(item -> result.add(deepSanitize(item)));
      return result;
    } else {
      return node;
    }
  }

  private void incrementDropped(String reason) {
    meterRegistry.counter("phoenixseal.realtime.events.dropped", "reason", reason).increment();
  }
}
