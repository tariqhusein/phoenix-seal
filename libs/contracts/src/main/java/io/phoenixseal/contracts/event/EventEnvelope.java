package io.phoenixseal.contracts.event;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * Canonical event envelope (ADR-0002 &#167;8.2): {@code type} + {@code version} form the canonical name
 * {@code <entity>.<action>.v<version>}, which is also the topic name.
 */
@JsonPropertyOrder({"eventId", "type", "version", "occurredAt", "producer", "correlationId", "conversationId", "payload"})
public class EventEnvelope<T> {

    private String eventId;

    private String type;

    private Integer version;

    private String occurredAt;

    private String producer;

    private String correlationId;

    private String conversationId;

    private T payload;

    public String getEventId() {
        return eventId;
    }

    public void setEventId(String eventId) {
        this.eventId = eventId;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }

    public String getOccurredAt() {
        return occurredAt;
    }

    public void setOccurredAt(String occurredAt) {
        this.occurredAt = occurredAt;
    }

    public String getProducer() {
        return producer;
    }

    public void setProducer(String producer) {
        this.producer = producer;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public void setCorrelationId(String correlationId) {
        this.correlationId = correlationId;
    }

    public String getConversationId() {
        return conversationId;
    }

    public void setConversationId(String conversationId) {
        this.conversationId = conversationId;
    }

    public T getPayload() {
        return payload;
    }

    public void setPayload(T payload) {
        this.payload = payload;
    }
}
