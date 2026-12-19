package io.phoenixseal.conversation.event;

import java.time.OffsetDateTime;
import java.util.UUID;

import io.phoenixseal.common.CorrelationIdHolder;
import io.phoenixseal.contracts.event.EventEnvelope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

/**
 * Service for publishing conversation events to Kafka.
 */
@Service
public class EventPublisher {

    private static final Logger log = LoggerFactory.getLogger(EventPublisher.class);
    private static final String PRODUCER = "conversation-service";

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final String topicPrefix;

    public EventPublisher(
            KafkaTemplate<String, String> kafkaTemplate,
            @Value("${conversation.events.topic-prefix:conversation}") String topicPrefix
    ) {
        this.kafkaTemplate = kafkaTemplate;
        this.topicPrefix = topicPrefix;
    }

    /**
     * Publish a conversation.created.v1 event.
     */
    public void publishConversationCreated(ConversationEvents.ConversationCreatedV1 payload) {
        publishEvent("conversation.created.v1", "conversation.created", payload.getConversationId(), payload);
    }

    /**
     * Publish a conversation.updated.v1 event.
     */
    public void publishConversationUpdated(ConversationEvents.ConversationUpdatedV1 payload) {
        publishEvent("conversation.updated.v1", "conversation.updated", payload.getConversationId(), payload);
    }

    /**
     * Publish a conversation.retention.updated.v1 event.
     */
    public void publishRetentionUpdated(ConversationEvents.ConversationRetentionUpdatedV1 payload) {
        publishEvent("conversation.retention.updated.v1", "conversation.retention.updated",
                payload.getConversationId(), payload);
    }

    /**
     * Publish a participant.added.v1 event.
     */
    public void publishParticipantAdded(ConversationEvents.ParticipantAddedV1 payload) {
        publishEvent("conversation.participant.added.v1", "participant.added",
                payload.getConversationId(), payload);
    }

    /**
     * Publish a participant.removed.v1 event.
     */
    public void publishParticipantRemoved(ConversationEvents.ParticipantRemovedV1 payload) {
        publishEvent("conversation.participant.removed.v1", "participant.removed",
                payload.getConversationId(), payload);
    }

    /**
     * Publish a participant.left.v1 event.
     */
    public void publishParticipantLeft(ConversationEvents.ParticipantLeftV1 payload) {
        publishEvent("conversation.participant.left.v1", "participant.left",
                payload.getConversationId(), payload);
    }

    /**
     * Publish a conversation.record.requested.v1 event.
     */
    public void publishRecordRequested(ConversationEvents.ConversationRecordRequestedV1 payload) {
        publishEvent("conversation.record.requested.v1", "conversation.record.requested",
                payload.getConversationId(), payload);
    }

    /**
     * Publish a conversation.record.approved.v1 event.
     */
    public void publishRecordApproved(ConversationEvents.ConversationRecordApprovedV1 payload) {
        publishEvent("conversation.record.approved.v1", "conversation.record.approved",
                payload.getConversationId(), payload);
    }

    /**
     * Publish a conversation.record.declined.v1 event.
     */
    public void publishRecordDeclined(ConversationEvents.ConversationRecordDeclinedV1 payload) {
        publishEvent("conversation.record.declined.v1", "conversation.record.declined",
                payload.getConversationId(), payload);
    }

    /**
     * Publish a conversation.record.revoked.v1 event.
     */
    public void publishRecordRevoked(ConversationEvents.ConversationRecordRevokedV1 payload) {
        publishEvent("conversation.record.revoked.v1", "conversation.record.revoked",
                payload.getConversationId(), payload);
    }

    /**
     * Publish a conversation.create.blocked.v1 event.
     */
    public void publishCreateBlocked(ConversationEvents.ConversationCreateBlockedV1 payload) {
        publishEvent("conversation.create.blocked.v1", "conversation.create.blocked",
                payload.getConversationId(), payload);
    }

    /**
     * Generic event publishing helper.
     */
    private <T> void publishEvent(String topicSuffix, String eventType, UUID conversationId, T payload) {
        String topic = topicPrefix == null || topicPrefix.isBlank()
                ? topicSuffix
                : topicPrefix + "." + topicSuffix;
        String eventId = UUID.randomUUID().toString();
        String correlationId = CorrelationIdHolder.get();
        String occurredAt = OffsetDateTime.now().toString();

        EventEnvelope<T> envelope = EventEnvelope.<T>builder()
                .eventId(eventId)
                .type(eventType)
                .version(1)
                .occurredAt(occurredAt)
                .producer(PRODUCER)
                .correlationId(correlationId)
                .conversationId(conversationId.toString())
                .payload(payload)
                .build();

        send(topic, conversationId.toString(), envelope);
    }

    /**
     * Send event to Kafka.
     */
    private <T> void send(String topic, String key, EventEnvelope<T> envelope) {
        try {
            String json = toJson(envelope);
            kafkaTemplate.send(topic, key, json)
                    .whenComplete((result, ex) -> {
                        if (ex != null) {
                            log.error("Failed to publish event to topic {}: {}", topic, ex.getMessage(), ex);
                        } else {
                            log.debug("Published event {} to topic {} partition {} offset {}",
                                    envelope.getEventId(), topic,
                                    result.getRecordMetadata().partition(),
                                    result.getRecordMetadata().offset());
                        }
                    });
        } catch (Exception e) {
            log.error("Error serializing event for topic {}: {}", topic, e.getMessage(), e);
        }
    }

    /**
     * Convert envelope to JSON.
     */
    private <T> String toJson(EventEnvelope<T> envelope) {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper()
                    .registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule())
                    .writeValueAsString(envelope);
        } catch (Exception e) {
            throw new RuntimeException("Failed to serialize event", e);
        }
    }
}
