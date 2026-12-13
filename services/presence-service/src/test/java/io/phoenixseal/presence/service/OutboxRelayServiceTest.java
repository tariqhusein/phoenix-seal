package io.phoenixseal.presence.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.phoenixseal.presence.model.PresenceOutbox;
import io.phoenixseal.presence.repository.PresenceOutboxRepository;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@ExtendWith(MockitoExtension.class)
class OutboxRelayServiceTest {

  @Mock PresenceOutboxRepository outboxRepository;

  @Mock KafkaTemplate<String, String> kafkaTemplate;

  @Mock TransactionalOperator transactionalOperator;

  OutboxRelayService relayService;

  @BeforeEach
  void setUp() {
    relayService = new OutboxRelayService(outboxRepository, kafkaTemplate, transactionalOperator);
    ReflectionTestUtils.setField(relayService, "batchSize", 100);
    ReflectionTestUtils.setField(relayService, "maxRetries", 5);

    @SuppressWarnings("unchecked")
    java.util.function.Function<Mono<?>, Mono<?>> identity = mono -> mono;
    lenient()
        .when(transactionalOperator.transactional(any(Mono.class)))
        .thenAnswer(invocation -> identity.apply(invocation.getArgument(0)));
  }

  @Test
  void publishesUnpublishedEventsAndMarksThemSent() {
    PresenceOutbox outbox = outbox(1L, 0);
    when(outboxRepository.findUnpublished(100)).thenReturn(Flux.just(outbox));
    when(kafkaTemplate.send("presence.events", "user.presence.v1", "{}"))
        .thenReturn(CompletableFuture.completedFuture(sendResult()));
    when(outboxRepository.markPublished(anyList(), any(Instant.class))).thenReturn(Mono.just(1));

    relayService.publishOutboxEvents();

    verify(outboxRepository, timeout(2000)).markPublished(eq(List.of(1L)), any(Instant.class));
  }

  @Test
  void recordsRetryWhenPublishingFails() {
    PresenceOutbox outbox = outbox(2L, 1);
    when(outboxRepository.findUnpublished(100)).thenReturn(Flux.just(outbox));
    when(kafkaTemplate.send(anyString(), anyString(), anyString()))
        .thenReturn(CompletableFuture.failedFuture(new RuntimeException("kafka down")));
    when(outboxRepository.incrementRetry(eq(2L), anyString())).thenReturn(Mono.just(1));

    relayService.publishOutboxEvents();

    verify(outboxRepository, timeout(2000)).incrementRetry(eq(2L), contains("kafka down"));
  }

  @Test
  void stopsRetryingOnceMaxRetriesIsReached() {
    PresenceOutbox outbox = outbox(3L, 5);
    when(outboxRepository.findUnpublished(100)).thenReturn(Flux.just(outbox));
    when(kafkaTemplate.send(anyString(), anyString(), anyString()))
        .thenReturn(CompletableFuture.failedFuture(new RuntimeException("kafka down")));
    when(outboxRepository.markPublished(anyList(), any(Instant.class))).thenReturn(Mono.just(1));

    relayService.publishOutboxEvents();

    verify(outboxRepository, timeout(2000)).markPublished(eq(List.of(3L)), any(Instant.class));
  }

  @Test
  void cleanupDeletesOldPublishedEvents() {
    when(outboxRepository.deleteOldPublished(any(Instant.class))).thenReturn(Mono.just(4));

    relayService.cleanupOldEvents();

    verify(outboxRepository, timeout(2000)).deleteOldPublished(any(Instant.class));
  }

  @Test
  void publishCycleSurvivesRepositoryFailure() {
    when(outboxRepository.findUnpublished(100))
        .thenReturn(Flux.error(new IllegalStateException("db down")));

    relayService.publishOutboxEvents();

    verify(outboxRepository, timeout(2000)).findUnpublished(100);
  }

  private PresenceOutbox outbox(long id, int retryCount) {
    PresenceOutbox outbox = new PresenceOutbox("user.presence.v1", "{}");
    outbox.setId(id);
    outbox.setRetryCount(retryCount);
    return outbox;
  }

  @SuppressWarnings("unchecked")
  private SendResult<String, String> sendResult() {
    return mock(SendResult.class, RETURNS_DEEP_STUBS);
  }
}
