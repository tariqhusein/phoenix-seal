package io.phoenixseal.gateway.realtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.phoenixseal.gateway.SecurityConfig;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.socket.CloseStatus;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

class ReactiveWebSocketHandlerTest {

  @Test
  void rejectsSessionsWithoutPreUpgradeToken() {
    WebSocketSession session = mock(WebSocketSession.class);
    when(session.getAttributes()).thenReturn(new ConcurrentHashMap<>());
    when(session.close(new CloseStatus(4401, "Unauthenticated"))).thenReturn(Mono.empty());
    ReactiveWebSocketHandler handler =
        new ReactiveWebSocketHandler(
            mock(SecurityConfig.class),
            new WebSocketRegistry(new SimpleMeterRegistry()),
            new SimpleMeterRegistry());

    handler.handle(session).block();

    verify(session).close(new CloseStatus(4401, "Unauthenticated"));
  }

  @Test
  void rejectsSessionsWithIncompleteHandshakeAttributes() {
    WebSocketSession session = mock(WebSocketSession.class);
    when(session.getAttributes()).thenReturn(new ConcurrentHashMap<>(Map.of("ws_token", "token")));
    when(session.close(new CloseStatus(4401, "Invalid handshake"))).thenReturn(Mono.empty());
    ReactiveWebSocketHandler handler =
        new ReactiveWebSocketHandler(
            mock(SecurityConfig.class),
            new WebSocketRegistry(new SimpleMeterRegistry()),
            new SimpleMeterRegistry());

    handler.handle(session).block();

    verify(session).close(new CloseStatus(4401, "Invalid handshake"));
  }

  @Test
  void registersProcessesMessagesAndCleansUpValidSession() {
    SimpleMeterRegistry meters = new SimpleMeterRegistry();
    WebSocketRegistry registry = new WebSocketRegistry(meters);
    WebSocketSession session = mock(WebSocketSession.class);
    Map<String, Object> attributes =
        new ConcurrentHashMap<>(
            Map.of(
                "ws_token", "token",
                "ws_user_id", "user",
                "ws_device_id", "device",
                "ws_exp", Instant.now().plusSeconds(120)));
    when(session.getAttributes()).thenReturn(attributes);
    when(session.isOpen()).thenReturn(false);
    WebSocketMessage pong = mock(WebSocketMessage.class);
    when(pong.getType()).thenReturn(WebSocketMessage.Type.TEXT);
    when(pong.getPayloadAsText()).thenReturn("pong");
    WebSocketMessage text = mock(WebSocketMessage.class);
    when(text.getType()).thenReturn(WebSocketMessage.Type.TEXT);
    when(text.getPayloadAsText()).thenReturn("client-event");
    when(session.receive()).thenReturn(Flux.just(pong, text));
    ReactiveWebSocketHandler handler =
        new ReactiveWebSocketHandler(mock(SecurityConfig.class), registry, meters);

    handler.handle(session).block();

    assertEquals(1, registry.getAllSessions().size());
  }
}
