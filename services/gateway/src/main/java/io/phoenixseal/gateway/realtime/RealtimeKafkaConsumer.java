package io.phoenixseal.gateway.realtime;

import io.micrometer.core.instrument.MeterRegistry;
import io.phoenixseal.contracts.event.EventEnvelope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

/**
 * Kafka consumer for realtime events. Consumes events from multiple topics and
 * normalizes/dispatches them.
 */
@Component
public class RealtimeKafkaConsumer {

  private static final Logger log = LoggerFactory.getLogger(RealtimeKafkaConsumer.class);

  private final EventNormalizer normalizer;
  private final EventDispatcher dispatcher;
  private final MeterRegistry meterRegistry;

  /**
   * Creates the realtime Kafka consumer.
   *
   * @param normalizer event normalizer
   * @param dispatcher event dispatcher
   * @param meterRegistry metrics registry
   */
  public RealtimeKafkaConsumer(
      EventNormalizer normalizer, EventDispatcher dispatcher, MeterRegistry meterRegistry) {
    this.normalizer = normalizer;
    this.dispatcher = dispatcher;
    this.meterRegistry = meterRegistry;
  }

  /** Consumes and dispatches a realtime event. */
  @KafkaListener(
      topics = {
        "message.created.v1",
        "message.status.v1",
        "message.deleted.v1",
        "conversation.conversation.created.v1",
        "conversation.conversation.updated.v1",
        "conversation.conversation.retention.updated.v1",
        "conversation.participant.added.v1",
        "conversation.participant.removed.v1",
        "conversation.participant.left.v1",
        "conversation.record.requested.v1",
        "conversation.record.approved.v1",
        "conversation.record.declined.v1",
        "conversation.record.revoked.v1",
        "conversation.create.blocked.v1",
        "presence.events"
      },
      groupId = "gateway-realtime",
      containerFactory = "kafkaListenerContainerFactory")
  public void consume(
      @Payload String message,
      @Header(KafkaHeaders.RECEIVED_TOPIC) String topic,
      @Header(KafkaHeaders.RECEIVED_PARTITION) int partition,
      @Header(KafkaHeaders.OFFSET) long offset,
      Acknowledgment ack) {

    try {
      log.debug("Received event from topic={}, partition={}, offset={}", topic, partition, offset);

      EventEnvelope<?> envelope =
          "presence.events".equals(topic)
              ? normalizer.normalizeRawPresence(message)
              : normalizer.normalize(message);
      if (envelope != null) {
        dispatcher.dispatch(envelope).subscribe();
      } else {
        log.debug("Event dropped during normalization, topic={}", topic);
      }

      ack.acknowledge();
      meterRegistry.counter("phoenixseal.realtime.kafka.consumed", "topic", topic).increment();

    } catch (Exception e) {
      log.error("Error processing Kafka message from topic={}: {}", topic, e.getMessage(), e);
      meterRegistry.counter("phoenixseal.realtime.kafka.errors", "topic", topic).increment();
      // Don't acknowledge - let it retry
    }
  }
}
