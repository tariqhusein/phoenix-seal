package io.phoenixseal.contracts.event;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Canonical event envelope (ADR-0002 &#167;8.2): {@code type} + {@code version} form the canonical
 * name {@code <entity>.<action>.v<version>}, which is also the topic name.
 */
@Data
@Builder
@NoArgsConstructor
@JsonPropertyOrder({
  "eventId",
  "type",
  "version",
  "occurredAt",
  "producer",
  "correlationId",
  "conversationId",
  "payload"
})
public class EventEnvelope<T> {

  private String eventId;

  private String type;

  private Integer version;

  private String occurredAt;

  private String producer;

  private String correlationId;

  private String conversationId;

  private T payload;
}
