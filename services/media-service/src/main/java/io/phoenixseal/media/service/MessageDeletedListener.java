package io.phoenixseal.media.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.contracts.event.EventEnvelope;
import io.phoenixseal.contracts.event.MessageDeletedV1;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

/**
 * Kafka listener for {@code message.deleted.v1} events that removes the linked media blob and
 * metadata idempotently. Storage failures propagate without acknowledging so the broker retries;
 * malformed or media-less events are acknowledged as no-ops.
 */
@Component
@Slf4j
public class MessageDeletedListener {

  private final MediaService mediaService;
  private final ObjectMapper objectMapper;

  /**
   * Wires the deletion listener to the media service and JSON mapper.
   *
   * @param mediaService the media service handling blob deletion
   * @param objectMapper the JSON mapper
   */
  public MessageDeletedListener(MediaService mediaService, ObjectMapper objectMapper) {
    this.mediaService = mediaService;
    this.objectMapper = objectMapper;
  }

  /**
   * Handles a raw {@code message.deleted.v1} event.
   *
   * @param payload the raw event envelope JSON
   * @param eventId optional event id used for logging
   * @param ack the manual acknowledgment handle
   */
  @KafkaListener(
      topics = "message.deleted.v1",
      groupId = "media-service-retention",
      containerFactory = "kafkaListenerContainerFactory")
  public void onMessageDeleted(
      String payload,
      @Header(value = "eventId", required = false) String eventId,
      Acknowledgment ack) {
    EventEnvelope<MessageDeletedV1> envelope;
    try {
      envelope =
          objectMapper.readValue(
              payload,
              objectMapper
                  .getTypeFactory()
                  .constructParametricType(EventEnvelope.class, MessageDeletedV1.class));
    } catch (Exception e) {
      log.warn("Ignoring malformed message.deleted.v1 event: eventId={}", eventId);
      ack.acknowledge();
      return;
    }
    if (envelope == null || envelope.getPayload() == null) {
      ack.acknowledge();
      return;
    }
    if (!"message.deleted".equals(envelope.getType())
        || !Integer.valueOf(1).equals(envelope.getVersion())) {
      ack.acknowledge();
      return;
    }
    String mediaIdText = envelope.getPayload().getMediaId();
    if (mediaIdText == null || mediaIdText.isBlank()) {
      ack.acknowledge();
      return;
    }
    UUID mediaId;
    try {
      mediaId = UUID.fromString(mediaIdText);
    } catch (IllegalArgumentException e) {
      log.warn("Ignoring invalid mediaId in message.deleted.v1: eventId={}", eventId);
      ack.acknowledge();
      return;
    }
    try {
      mediaService.deleteBlob(mediaId);
      ack.acknowledge();
    } catch (Exception e) {
      log.error("Failed to delete media for message.deleted.v1: eventId={}", eventId, e);
      throw e;
    }
  }
}
