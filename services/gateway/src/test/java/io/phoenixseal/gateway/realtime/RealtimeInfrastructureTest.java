package io.phoenixseal.gateway.realtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import feign.RequestTemplate;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.phoenixseal.common.security.UserContext;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;
import reactor.core.publisher.Mono;

class RealtimeInfrastructureTest {

  @AfterEach
  void clearUserContext() {
    UserContext.clear();
  }

  @Test
  void userClientInterceptorAddsRequesterAndCorrelationHeaders() {
    RequestTemplate template = new RequestTemplate();
    UserServiceClientConfig config = new UserServiceClientConfig();
    UserContext.set("user", "correlation");

    config.correlationIdInterceptor().apply(template);

    assertEquals("correlation", template.headers().get("X-Correlation-Id").iterator().next());
    assertEquals(
        "gateway-realtime", template.headers().get("X-Internal-Requester").iterator().next());
  }

  @Test
  void userClientInterceptorPreservesExistingRequesterWithoutContext() {
    RequestTemplate template = new RequestTemplate();
    template.header("X-Internal-Requester", "existing");

    new UserServiceClientConfig().correlationIdInterceptor().apply(template);

    assertEquals("existing", template.headers().get("X-Internal-Requester").iterator().next());
  }

  @Test
  void conversationClientInterceptorAddsRequesterHeader() {
    RequestTemplate template = new RequestTemplate();

    new ConversationServiceClientConfig().internalRequesterInterceptor().apply(template);

    assertEquals(
        "gateway-realtime", template.headers().get("X-Internal-Requester").iterator().next());
  }

  @Test
  void kafkaConsumerAcknowledgesValidNormalAndPresenceEvents() {
    EventNormalizer normalizer = mock(EventNormalizer.class);
    EventDispatcher dispatcher = mock(EventDispatcher.class);
    SimpleMeterRegistry meters = new SimpleMeterRegistry();
    final Acknowledgment acknowledgment = mock(Acknowledgment.class);
    io.phoenixseal.contracts.event.EventEnvelope<?> envelope =
        io.phoenixseal.contracts.event.EventEnvelope.of(Map.of("ok", true));
    doReturn(envelope).when(normalizer).normalize("normal");
    doReturn(envelope).when(normalizer).normalizeRawPresence("presence");
    when(dispatcher.dispatch(envelope)).thenReturn(Mono.empty());
    RealtimeKafkaConsumer consumer = new RealtimeKafkaConsumer(normalizer, dispatcher, meters);

    consumer.consume("normal", "message.created.v1", 0, 1, acknowledgment);
    consumer.consume("presence", "presence.events", 0, 2, acknowledgment);

    verify(acknowledgment, org.mockito.Mockito.times(2)).acknowledge();
    assertEquals(
        1,
        meters
            .get("phoenixseal.realtime.kafka.consumed")
            .tag("topic", "message.created.v1")
            .counter()
            .count(),
        0.01);
  }

  @Test
  void kafkaConsumerAcknowledgesDroppedEventsAndCountsErrors() {
    EventNormalizer normalizer = mock(EventNormalizer.class);
    EventDispatcher dispatcher = mock(EventDispatcher.class);
    SimpleMeterRegistry meters = new SimpleMeterRegistry();
    Acknowledgment acknowledgment = mock(Acknowledgment.class);
    when(normalizer.normalize("dropped")).thenReturn(null);
    when(normalizer.normalize("error")).thenThrow(new RuntimeException("bad"));
    RealtimeKafkaConsumer consumer = new RealtimeKafkaConsumer(normalizer, dispatcher, meters);

    consumer.consume("dropped", "message.created.v1", 0, 1, acknowledgment);
    consumer.consume("error", "message.created.v1", 0, 2, acknowledgment);

    verify(acknowledgment).acknowledge();
    assertTrue(
        meters
                .get("phoenixseal.realtime.kafka.errors")
                .tag("topic", "message.created.v1")
                .counter()
                .count()
            > 0);
  }
}
