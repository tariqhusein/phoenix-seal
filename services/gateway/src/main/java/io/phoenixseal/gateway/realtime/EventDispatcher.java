package io.phoenixseal.gateway.realtime;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.phoenixseal.contracts.event.EventEnvelope;
import io.phoenixseal.contracts.event.MessageCreatedV1;
import io.phoenixseal.contracts.event.MessageDeletedV1;
import io.phoenixseal.contracts.event.MessageStatusV1;
import io.phoenixseal.contracts.event.UserPresenceV1;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.WebSocketSession;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * Dispatches normalized events to WebSocket sessions based on audience resolution. Fail-closed on
 * lookup errors.
 */
@Component
public class EventDispatcher {

  private static final Logger log = LoggerFactory.getLogger(EventDispatcher.class);

  private final WebSocketRegistry registry;
  private final ConversationServiceClient conversationClient;
  private final UserServiceClient userClient;
  private final ObjectMapper objectMapper = new ObjectMapper();
  private final MeterRegistry meterRegistry;
  private final Timer pushLatencyTimer;

  /**
   * Creates the event dispatcher.
   *
   * @param registry active WebSocket registry
   * @param conversationClient conversation participant client
   * @param userClient user/contact client
   * @param meterRegistry metrics registry
   */
  public EventDispatcher(
      WebSocketRegistry registry,
      ConversationServiceClient conversationClient,
      UserServiceClient userClient,
      MeterRegistry meterRegistry) {
    this.registry = registry;
    this.conversationClient = conversationClient;
    this.userClient = userClient;
    this.meterRegistry = meterRegistry;
    this.pushLatencyTimer =
        Timer.builder("phoenixseal.realtime.push.latency")
            .description("Push latency from event occurrence to WebSocket send")
            .publishPercentiles(0.5, 0.95)
            .register(meterRegistry);
  }

  /** Dispatches an event to appropriate WebSocket sessions. */
  public Mono<Void> dispatch(EventEnvelope<?> envelope) {
    return Mono.fromRunnable(() -> dispatchBlocking(envelope))
        .subscribeOn(Schedulers.boundedElastic())
        .then();
  }

  private void dispatchBlocking(EventEnvelope<?> envelope) {
    Instant startTime = Instant.now();
    String eventType = envelope.getType();

    try {
      switch (eventType) {
        case "message.created" -> dispatchMessageCreated(envelope);
        case "message.status" -> dispatchMessageStatus(envelope);
        case "message.deleted" -> dispatchMessageDeleted(envelope);
        case "conversation.conversation.created",
                "conversation.conversation.updated",
                "conversation.conversation.retention.updated",
                "conversation.participant.added",
                "conversation.participant.removed",
                "conversation.participant.left",
                "conversation.record.requested",
                "conversation.record.approved",
                "conversation.record.declined",
                "conversation.record.revoked" ->
            dispatchConversationEvent(envelope);
        case "conversation.create.blocked" -> dispatchCreateBlocked(envelope);
        case "user.presence" -> dispatchUserPresence(envelope);
        default -> log.debug("No dispatch handler for event type: {}", eventType);
      }
    } finally {
      long latencyMs = java.time.Duration.between(startTime, Instant.now()).toMillis();
      pushLatencyTimer.record(java.time.Duration.ofMillis(latencyMs));
      meterRegistry
          .counter("phoenixseal.realtime.events.dispatched", "type", eventType)
          .increment();
    }
  }

  private void dispatchMessageCreated(EventEnvelope<?> envelope) {
    if (!(envelope.getPayload() instanceof MessageCreatedV1 payload)) {
      return;
    }

    String conversationId = envelope.getConversationId();
    if (conversationId == null) {
      log.warn("message.created missing conversationId");
      return;
    }

    // Get current participants
    List<String> participantIds = getParticipantIds(UUID.fromString(conversationId));
    if (participantIds == null) {
      // Fail-closed: lookup error, no push
      return;
    }

    String senderDeviceId = payload.getSenderDeviceId();
    List<String> recipientDeviceIds = payload.getRecipientDeviceIds();

    // Push to each participant's connected devices (except sender's own device)
    for (String participantId : participantIds) {
      if (participantId.equals(payload.getSenderUserId())) {
        // Sender: push to their OTHER devices only
        pushToUserDevices(participantId, envelope, senderDeviceId);
      } else {
        // Recipient: push to all their connected devices
        // recipientDeviceIds is a hint only; we push to all connected devices of the
        // participant
        pushToUserDevices(participantId, envelope, null);
      }
    }
  }

  private void dispatchMessageStatus(EventEnvelope<?> envelope) {
    if (!(envelope.getPayload() instanceof MessageStatusV1 payload)) {
      return;
    }

    String conversationId = envelope.getConversationId();
    if (conversationId == null) {
      return;
    }

    List<String> participantIds = getParticipantIds(UUID.fromString(conversationId));
    if (participantIds == null) {
      return;
    }

    for (String participantId : participantIds) {
      pushToUserDevices(participantId, envelope, null);
    }
  }

  private void dispatchMessageDeleted(EventEnvelope<?> envelope) {
    if (!(envelope.getPayload() instanceof MessageDeletedV1 payload)) {
      return;
    }

    String conversationId = envelope.getConversationId();
    if (conversationId == null) {
      return;
    }

    List<String> participantIds = getParticipantIds(UUID.fromString(conversationId));
    if (participantIds == null) {
      return;
    }

    for (String participantId : participantIds) {
      pushToUserDevices(participantId, envelope, null);
    }
  }

  private void dispatchConversationEvent(EventEnvelope<?> envelope) {
    String conversationId = envelope.getConversationId();
    if (conversationId == null) {
      return;
    }

    List<String> participantIds = getParticipantIds(UUID.fromString(conversationId));
    if (participantIds == null) {
      return;
    }

    for (String participantId : participantIds) {
      pushToUserDevices(participantId, envelope, null);
    }
  }

  private void dispatchCreateBlocked(EventEnvelope<?> envelope) {
    // conversation.create.blocked -> payload has blockerId/blockedId
    // Push only to the blocked user (blockedId)
    JsonNode payload = (JsonNode) envelope.getPayload();
    if (payload == null || !payload.has("blockedId")) {
      return;
    }

    String blockedId = payload.get("blockedId").asText();
    pushToUserDevices(blockedId, envelope, null);
  }

  private void dispatchUserPresence(EventEnvelope<?> envelope) {
    if (!(envelope.getPayload() instanceof UserPresenceV1 payload)) {
      return;
    }

    String presenceUserId = payload.userId().toString();
    String newPresence = payload.newPresence();

    // Presence goes to:
    // 1. The user themselves (all their devices)
    // 2. Connected viewers whose contact status with presenceUserId is ACCEPTED

    // Push to self
    pushToUserDevices(presenceUserId, envelope, null);

    // For presence, we need to find all connected users and check contact status
    // This is a fanout - we check each connected user
    for (WebSocketSessionInfo session : registry.getAllSessions()) {
      String viewerId = session.userId();
      if (!viewerId.equals(presenceUserId)) {
        // Check contact status: viewer -> presenceUserId
        checkContactAndPush(viewerId, presenceUserId, envelope, session);
      }
    }
  }

  private void checkContactAndPush(
      String viewerId,
      String presenceUserId,
      EventEnvelope<?> envelope,
      WebSocketSessionInfo viewerSession) {
    try {
      var response = userClient.getContactStatus(UUID.fromString(presenceUserId), viewerId);
      if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
        String status = response.getBody().status();
        if ("ACCEPTED".equals(status)) {
          // Only push to this specific session (device)
          sendToSession(viewerSession, envelope);
        }
        // PENDING, BLOCKED, NOT_FOUND -> suppressed
      }
    } catch (Exception e) {
      log.debug(
          "Contact status check failed for viewer={}, presenceUser={}: {}",
          viewerId,
          presenceUserId,
          e.getMessage());
      // Fail-closed: no push on error
    }
  }

  private void pushToUserDevices(String userId, EventEnvelope<?> envelope, String excludeDeviceId) {
    Instant occurredAt = parseOccurredAt(envelope.getOccurredAt());

    for (WebSocketSessionInfo session : registry.getSessionsForUser(userId)) {
      // Only push to sessions connected before or at event occurrence
      if (session.connectedAt().isAfter(occurredAt)) {
        continue;
      }
      // Exclude sender's own device for message.created
      if (excludeDeviceId != null && session.deviceId().equals(excludeDeviceId)) {
        continue;
      }
      sendToSession(session, envelope);
    }
  }

  private void sendToSession(WebSocketSessionInfo sessionInfo, EventEnvelope<?> envelope) {
    try {
      WebSocketSession session = sessionInfo.session();
      if (session.isOpen()) {
        String json = objectMapper.writeValueAsString(envelope);
        session
            .send(Mono.just(session.textMessage(json)))
            .doOnSuccess(
                ignored ->
                    registry.updateLastActivity(
                        sessionInfo.userId(), sessionInfo.deviceId(), Instant.now()))
            .subscribe(null, error -> log.debug("Failed to send WebSocket frame", error));
      }
    } catch (Exception e) {
      log.debug(
          "Failed to send to session userId={}, deviceId={}: {}",
          sessionInfo.userId(),
          sessionInfo.deviceId(),
          e.getMessage());
    }
  }

  private List<String> getParticipantIds(UUID conversationId) {
    try {
      var response = conversationClient.getParticipantIds(conversationId, "gateway-realtime");
      if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
        return response.getBody();
      }
      log.warn(
          "Failed to get participants for conversation {}: status={}",
          conversationId,
          response.getStatusCode());
      return null; // Fail-closed
    } catch (Exception e) {
      log.warn(
          "Error getting participants for conversation {}: {}", conversationId, e.getMessage());
      return null; // Fail-closed
    }
  }

  private Instant parseOccurredAt(String occurredAt) {
    try {
      return Instant.parse(occurredAt);
    } catch (Exception e) {
      return Instant.now();
    }
  }
}
