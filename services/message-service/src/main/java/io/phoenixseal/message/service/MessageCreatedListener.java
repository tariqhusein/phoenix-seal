package io.phoenixseal.message.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.contracts.event.EventEnvelope;
import io.phoenixseal.contracts.event.MessageCreatedV1;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

/** Kafka listener for message.created.v1 events to trigger fanout. */
@Component
@RequiredArgsConstructor
@Slf4j
public class MessageCreatedListener {

  private final FanoutService fanoutService;
  private final ObjectMapper objectMapper;

  /**
   * Handles message.created.v1 events by triggering the fanout process.
   *
   * @param payload the event payload
   * @param eventId the event ID
   * @param type the event type
   * @param version the event version
   * @param correlationId optional correlation ID
   * @param ack the acknowledgment for manual commit
   */
  @KafkaListener(
      topics = "message.created.v1",
      groupId = "message-service-fanout",
      containerFactory = "kafkaListenerContainerFactory")
  public void onMessageCreated(
      String payload,
      @Header("eventId") String eventId,
      @Header("type") String type,
      @Header("version") Integer version,
      @Header(value = "correlationId", required = false) String correlationId,
      Acknowledgment ack) {

    log.debug("Received message.created.v1 event: eventId={}, correlationId={}",
        eventId, correlationId);

    try {
      EventEnvelope<MessageCreatedV1> envelope = objectMapper.readValue(
          payload,
          objectMapper
              .getTypeFactory()
              .constructParametricType(EventEnvelope.class, MessageCreatedV1.class));

      // Validate event
      if (envelope == null || envelope.getPayload() == null) {
        log.warn("Invalid message.created.v1 event: missing payload");
        ack.acknowledge(); // Skip invalid events
        return;
      }

      if (!"message.created".equals(envelope.getType()) || envelope.getVersion() != 1) {
        log.warn("Unexpected event type/version: type={}, version={}",
            envelope.getType(), envelope.getVersion());
        ack.acknowledge();
        return;
      }

      // Process fanout
      fanoutService.processMessageCreated(envelope);

      ack.acknowledge();
    } catch (Exception e) {
      log.error("Failed to process message.created.v1 event: eventId={}", eventId, e);
      // Don't acknowledge - let it retry
      throw new RuntimeException(e);
    }
  }
}
