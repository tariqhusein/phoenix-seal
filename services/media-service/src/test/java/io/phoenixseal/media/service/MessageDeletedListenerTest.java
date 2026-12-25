package io.phoenixseal.media.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.common.web.RequestRejectedException;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;

class MessageDeletedListenerTest {

  private static final UUID MEDIA_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000901");

  private MediaService mediaService;
  private Acknowledgment ack;
  private MessageDeletedListener listener;

  @BeforeEach
  void setUp() {
    mediaService = mock(MediaService.class);
    ack = mock(Acknowledgment.class);
    listener = new MessageDeletedListener(mediaService, new ObjectMapper());
  }

  @Test
  void validEventDeletesLinkedMediaAndAcknowledges() {
    String payload = envelope("message.deleted", 1, "\"mediaId\":\"" + MEDIA_ID + "\"");

    listener.onMessageDeleted(payload, "evt-1", ack);

    verify(mediaService).deleteBlob(MEDIA_ID);
    verify(ack).acknowledge();
  }

  @Test
  void malformedJsonIsAcknowledgedAsNoOp() {
    listener.onMessageDeleted("{not-json", "evt-2", ack);

    verify(ack).acknowledge();
    verifyNoInteractions(mediaService);
  }

  @Test
  void wrongEventTypeIsAcknowledgedAsNoOp() {
    String payload = envelope("message.created", 1, "\"mediaId\":\"" + MEDIA_ID + "\"");

    listener.onMessageDeleted(payload, "evt-3", ack);

    verify(ack).acknowledge();
    verifyNoInteractions(mediaService);
  }

  @Test
  void wrongEventVersionIsAcknowledgedAsNoOp() {
    String payload = envelope("message.deleted", 2, "\"mediaId\":\"" + MEDIA_ID + "\"");

    listener.onMessageDeleted(payload, "evt-4", ack);

    verify(ack).acknowledge();
    verifyNoInteractions(mediaService);
  }

  @Test
  void missingOrBlankMediaIdIsAcknowledgedAsNoOp() {
    String missing = envelope("message.deleted", 1, "\"reason\":\"RETENTION_EXPIRED\"");
    String blank = envelope("message.deleted", 1, "\"mediaId\":\"  \"");

    listener.onMessageDeleted(missing, "evt-5", ack);
    listener.onMessageDeleted(blank, "evt-6", ack);

    verify(ack, org.mockito.Mockito.times(2)).acknowledge();
    verifyNoInteractions(mediaService);
  }

  @Test
  void invalidMediaIdIsAcknowledgedAsNoOp() {
    String payload = envelope("message.deleted", 1, "\"mediaId\":\"not-a-uuid\"");

    listener.onMessageDeleted(payload, "evt-7", ack);

    verify(ack).acknowledge();
    verifyNoInteractions(mediaService);
  }

  @Test
  void nullPayloadIsAcknowledgedAsNoOp() {
    String payload = "{\"type\":\"message.deleted\",\"version\":1,\"payload\":null}";

    listener.onMessageDeleted(payload, "evt-8", ack);

    verify(ack).acknowledge();
    verifyNoInteractions(mediaService);
  }

  @Test
  void storageFailurePropagatesWithoutAcknowledging() {
    String payload = envelope("message.deleted", 1, "\"mediaId\":\"" + MEDIA_ID + "\"");
    doThrow(
            new RequestRejectedException(
                503, "service-unavailable", "Object storage is unavailable", null))
        .when(mediaService)
        .deleteBlob(MEDIA_ID);

    assertThatThrownBy(() -> listener.onMessageDeleted(payload, "evt-9", ack))
        .isInstanceOf(RequestRejectedException.class);

    verify(mediaService).deleteBlob(MEDIA_ID);
    verify(ack, never()).acknowledge();
  }

  private static String envelope(String type, int version, String payloadFields) {
    return "{\"eventId\":\"evt\",\"type\":\"" + type + "\",\"version\":" + version
        + ",\"payload\":{\"conversationId\":\"00000000-0000-4000-8000-000000000001\","
        + "\"messageSeq\":100,\"deletedAt\":\"2026-12-24T00:00:00Z\","
        + "\"reason\":\"RETENTION_EXPIRED\"," + payloadFields + "}}";
  }
}
