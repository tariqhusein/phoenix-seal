package io.phoenixseal.presence.model;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

/**
 * Transactional outbox for presence events. Events are written to this table within the same
 * transaction as the state change, then published asynchronously by a relay.
 */
@Table("presence_outbox")
public class PresenceOutbox {

  @Id private Long id;

  @Column("event_type")
  private String eventType;

  private String payload;

  @Column("created_at")
  private Instant createdAt;

  @Column("published_at")
  private Instant publishedAt;

  @Column("retry_count")
  private int retryCount;

  @Column("last_error")
  private String lastError;

  /** Creates an empty outbox entry for persistence mapping. */
  public PresenceOutbox() {}

  /**
   * Creates an unpublished outbox entry.
   *
   * @param eventType the event type name
   * @param payload the serialized event payload
   */
  public PresenceOutbox(String eventType, String payload) {
    this.eventType = eventType;
    this.payload = payload;
    this.createdAt = Instant.now();
    this.retryCount = 0;
  }

  public Long getId() {
    return id;
  }

  public void setId(Long id) {
    this.id = id;
  }

  public String getEventType() {
    return eventType;
  }

  public void setEventType(String eventType) {
    this.eventType = eventType;
  }

  public String getPayload() {
    return payload;
  }

  public void setPayload(String payload) {
    this.payload = payload;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(Instant createdAt) {
    this.createdAt = createdAt;
  }

  public Instant getPublishedAt() {
    return publishedAt;
  }

  public void setPublishedAt(Instant publishedAt) {
    this.publishedAt = publishedAt;
  }

  public int getRetryCount() {
    return retryCount;
  }

  public void setRetryCount(int retryCount) {
    this.retryCount = retryCount;
  }

  public String getLastError() {
    return lastError;
  }

  public void setLastError(String lastError) {
    this.lastError = lastError;
  }

  /** Marks this entry as published now. */
  public void markPublished() {
    this.publishedAt = Instant.now();
  }

  /**
   * Records a failed publish attempt.
   *
   * @param error the error message to store
   */
  public void incrementRetry(String error) {
    this.retryCount++;
    this.lastError = error;
  }
}
