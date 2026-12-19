package io.phoenixseal.gateway.realtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.web.reactive.socket.CloseStatus;
import org.springframework.web.reactive.socket.WebSocketSession;
import reactor.core.publisher.Mono;

/** Unit coverage for the realtime transport primitives. */
class RealtimeComponentsTest {

  @Test
  void rawPresenceIsWrappedAsCanonicalEvent() {
    EventNormalizer normalizer = new EventNormalizer(new SimpleMeterRegistry());

    var event =
        normalizer.normalizeRawPresence(
            """
            {"userId":"11111111-1111-1111-1111-111111111111",
            "newPresence":"ONLINE","changedAt":"2026-12-19T10:15:30Z"}
            """);

    assertNotNull(event);
    assertEquals("user.presence", event.getType());
    assertEquals(1, event.getVersion());
    assertEquals("presence-service", event.getProducer());
  }

  @Test
  void invalidPresenceIsDropped() {
    EventNormalizer normalizer = new EventNormalizer(new SimpleMeterRegistry());

    assertNull(normalizer.normalizeRawPresence("{\"userId\":\"bad\"}"));
  }

  @Test
  void forbiddenKeysAreRemovedRecursively() throws Exception {
    EventNormalizer normalizer = new EventNormalizer(new SimpleMeterRegistry());

    var event =
        normalizer.normalize(
            """
            {
              "type":"conversation.conversation.created",
              "version":1,
              "payload":{
                "conversationId":"c",
                "type":"DIRECT",
                "participants":["u"],
                "createdBy":"u",
                "ciphertext":"secret",
                "nested":{"privateKey":"secret","safe":"ok"}
              }
            }
            """);

    assertNotNull(event);
    String serialized = new ObjectMapper().writeValueAsString(event.getPayload());
    assertTrue(!serialized.contains("ciphertext"));
    assertTrue(!serialized.contains("privateKey"));
    assertTrue(serialized.contains("\"safe\":\"ok\""));
  }

  @Test
  void rateLimiterAllowsTenAttemptsAndRejectsTheEleventh() {
    ConnectionRateLimiter limiter = new ConnectionRateLimiter(10, 60, new SimpleMeterRegistry());

    for (int attempt = 0; attempt < 10; attempt++) {
      assertTrue(limiter.tryAcquire("u", "d"));
    }

    assertTrue(!limiter.tryAcquire("u", "d"));
    assertTrue(limiter.getRetryAfterSeconds("u", "d") > 0);
  }

  @Test
  void registryReplacementDoesNotIncreaseActiveGaugeOrRemoveReplacement() {
    SimpleMeterRegistry meters = new SimpleMeterRegistry();
    WebSocketRegistry registry = new WebSocketRegistry(meters);
    WebSocketSession firstSocket = mock(WebSocketSession.class);
    WebSocketSession secondSocket = mock(WebSocketSession.class);
    org.mockito.Mockito.when(firstSocket.isOpen()).thenReturn(true);
    org.mockito.Mockito.when(secondSocket.isOpen()).thenReturn(true);
    Instant now = Instant.now();
    WebSocketSessionInfo first = new WebSocketSessionInfo(firstSocket, "u", "d", now, now, now);
    WebSocketSessionInfo second = new WebSocketSessionInfo(secondSocket, "u", "d", now, now, now);

    registry.register(first);
    registry.register(second);

    assertEquals(1, meters.get("phoenixseal.realtime.sockets.active").gauge().value(), 0.01);
    assertEquals(
        1, meters.get("phoenixseal.realtime.sockets.per_device.max").gauge().value(), 0.01);
    assertNull(registry.unregister(first));
    assertEquals(second, registry.get("u", "d"));
  }

  @Test
  void reaperClosesExpiredToken() {
    SimpleMeterRegistry meters = new SimpleMeterRegistry();
    WebSocketRegistry registry = new WebSocketRegistry(meters);
    WebSocketSession session = openSession();
    Instant now = Instant.now();
    when(session.getAttributes())
        .thenReturn(
            new java.util.concurrent.ConcurrentHashMap<>(
                java.util.Map.of("ws_exp", now.minusSeconds(1))));
    WebSocketSessionInfo info =
        new WebSocketSessionInfo(session, "u", "d", now.minusSeconds(200), now, now);
    registry.register(info);

    new WebSocketSessionReaper(registry, new ConnectionRateLimiter(10, 60, meters), meters).reap();

    verify(session).close(new CloseStatus(4401, "Token expired"));
    assertTrue(registry.getAllSessions().isEmpty());
  }

  @Test
  void reaperClosesMissedKeepaliveAndIdleSockets() {
    SimpleMeterRegistry meters = new SimpleMeterRegistry();
    WebSocketRegistry registry = new WebSocketRegistry(meters);
    WebSocketSession keepalive = openSession();
    WebSocketSession idle = openSession();
    Instant now = Instant.now();
    when(keepalive.getAttributes()).thenReturn(new java.util.concurrent.ConcurrentHashMap<>());
    when(idle.getAttributes()).thenReturn(new java.util.concurrent.ConcurrentHashMap<>());
    registry.register(
        new WebSocketSessionInfo(
            keepalive, "u1", "d1", now.minusSeconds(100), now.minusSeconds(61), now));
    registry.register(
        new WebSocketSessionInfo(
            idle, "u2", "d2", now.minusSeconds(200), now, now.minusSeconds(121)));

    new WebSocketSessionReaper(registry, new ConnectionRateLimiter(10, 60, meters), meters).reap();

    verify(keepalive).close(new CloseStatus(4408, "Keepalive timeout"));
    verify(idle).close(new CloseStatus(4400, "Idle timeout"));
  }

  @Test
  void dispatcherPushesOnlyParticipantsAndExcludesSenderDevice() {
    SimpleMeterRegistry meters = new SimpleMeterRegistry();
    WebSocketRegistry registry = new WebSocketRegistry(meters);
    final ConversationServiceClient conversations = mock(ConversationServiceClient.class);
    final UserServiceClient users = mock(UserServiceClient.class);
    final UUID conversationId = UUID.randomUUID();
    String sender = UUID.randomUUID().toString();
    String senderDevice = UUID.randomUUID().toString();
    String participant = UUID.randomUUID().toString();
    Instant connected = Instant.now().minusSeconds(10);
    WebSocketSession senderSocket = openSession();
    WebSocketSession senderOtherSocket = openSession();
    WebSocketSession participantSocket = openSession();
    registry.register(
        new WebSocketSessionInfo(
            senderSocket, sender, senderDevice, connected, connected, connected));
    registry.register(
        new WebSocketSessionInfo(
            senderOtherSocket, sender, "other-device", connected, connected, connected));
    registry.register(
        new WebSocketSessionInfo(
            participantSocket, participant, "participant-device", connected, connected, connected));
    when(conversations.getParticipantIds(conversationId, "gateway-realtime"))
        .thenReturn(ResponseEntity.ok(List.of(sender, participant)));
    when(senderSocket.textMessage(org.mockito.ArgumentMatchers.anyString()))
        .thenReturn(mock(org.springframework.web.reactive.socket.WebSocketMessage.class));
    when(senderOtherSocket.textMessage(org.mockito.ArgumentMatchers.anyString()))
        .thenReturn(mock(org.springframework.web.reactive.socket.WebSocketMessage.class));
    when(participantSocket.textMessage(org.mockito.ArgumentMatchers.anyString()))
        .thenReturn(mock(org.springframework.web.reactive.socket.WebSocketMessage.class));
    when(senderSocket.send(org.mockito.ArgumentMatchers.any())).thenReturn(Mono.empty());
    when(senderOtherSocket.send(org.mockito.ArgumentMatchers.any())).thenReturn(Mono.empty());
    when(participantSocket.send(org.mockito.ArgumentMatchers.any())).thenReturn(Mono.empty());

    var payload = new io.phoenixseal.contracts.event.MessageCreatedV1();
    payload.setMessageId("message");
    payload.setSeq(1L);
    payload.setSenderUserId(sender);
    payload.setSenderDeviceId(senderDevice);
    var envelope =
        io.phoenixseal.contracts.event.EventEnvelope.builder()
            .eventId("event")
            .type("message.created")
            .version(1)
            .occurredAt(Instant.now().minusSeconds(1).toString())
            .producer("message-service")
            .conversationId(conversationId.toString())
            .payload(payload)
            .build();

    new EventDispatcher(registry, conversations, users, meters).dispatch(envelope).block();

    verify(senderOtherSocket).send(org.mockito.ArgumentMatchers.any());
    verify(participantSocket).send(org.mockito.ArgumentMatchers.any());
    verify(senderSocket, org.mockito.Mockito.never()).send(org.mockito.ArgumentMatchers.any());
  }

  private WebSocketSession openSession() {
    WebSocketSession session = mock(WebSocketSession.class);
    when(session.isOpen()).thenReturn(true);
    when(session.close(org.mockito.ArgumentMatchers.any())).thenReturn(Mono.empty());
    return session;
  }
}
