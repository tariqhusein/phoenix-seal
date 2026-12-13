package io.phoenixseal.presence.service;

import io.phoenixseal.presence.model.PresenceOutbox;
import io.phoenixseal.presence.repository.PresenceOutboxRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

/**
 * Relay service that publishes outbox events to Kafka. Runs periodically to process unpublished
 * events.
 */
@Service
public class OutboxRelayService {

  private static final Logger log = LoggerFactory.getLogger(OutboxRelayService.class);

  private final PresenceOutboxRepository outboxRepository;
  private final KafkaTemplate<String, String> kafkaTemplate;
  private final TransactionalOperator transactionalOperator;

  @Value("${presence.outbox.batch-size:100}")
  private int batchSize;

  @Value("${presence.outbox.max-retries:5}")
  private int maxRetries;

  /**
   * Creates the outbox relay service.
   *
   * @param outboxRepository repository for outbox entries
   * @param kafkaTemplate template used to publish events
   * @param transactionalOperator operator for reactive transactions
   */
  public OutboxRelayService(
      PresenceOutboxRepository outboxRepository,
      KafkaTemplate<String, String> kafkaTemplate,
      TransactionalOperator transactionalOperator) {
    this.outboxRepository = outboxRepository;
    this.kafkaTemplate = kafkaTemplate;
    this.transactionalOperator = transactionalOperator;
  }

  /** Scheduled task to publish outbox events. Runs every 5 seconds. */
  @Scheduled(fixedDelay = 5000)
  public void publishOutboxEvents() {
    log.debug("Polling outbox for unpublished events");

    outboxRepository
        .findUnpublished(batchSize)
        .flatMap(this::publishEvent)
        .then()
        .doOnSuccess(v -> log.debug("Outbox publish cycle completed"))
        .doOnError(e -> log.error("Outbox publish cycle failed", e))
        .subscribe();
  }

  /** Publishes a single outbox event to Kafka. */
  private Mono<Void> publishEvent(PresenceOutbox outbox) {
    String topic = "presence.events";
    String key = outbox.getEventType(); // Use event type as key for partitioning

    return Mono.fromFuture(kafkaTemplate.send(topic, key, outbox.getPayload()))
        .doOnSuccess(
            result -> {
              log.debug(
                  "Published event {} to topic {} partition {} offset {}",
                  outbox.getId(),
                  topic,
                  result.getRecordMetadata().partition(),
                  result.getRecordMetadata().offset());
            })
        .flatMap(result -> markPublished(outbox.getId()))
        .onErrorResume(
            e -> {
              log.warn("Failed to publish event {}: {}", outbox.getId(), e.getMessage());
              return handlePublishFailure(outbox, e);
            });
  }

  /** Marks an outbox event as published. */
  private Mono<Void> markPublished(Long id) {
    Instant now = Instant.now();
    return outboxRepository
        .markPublished(List.of(id), now)
        .as(transactionalOperator::transactional)
        .then();
  }

  /** Handles publish failure with retry logic. */
  private Mono<Void> handlePublishFailure(PresenceOutbox outbox, Throwable error) {
    if (outbox.getRetryCount() >= maxRetries) {
      log.error(
          "Event {} exceeded max retries ({}), moving to dead letter", outbox.getId(), maxRetries);
      // Could implement dead letter queue here
      return markPublished(outbox.getId()); // Mark as published to stop retrying
    }

    return outboxRepository
        .incrementRetry(outbox.getId(), error.getMessage())
        .as(transactionalOperator::transactional)
        .then();
  }

  /** Cleanup old published events. Runs daily. */
  @Scheduled(cron = "0 0 3 * * ?") // 3 AM daily
  public void cleanupOldEvents() {
    Instant cutoff = Instant.now().minus(Duration.ofDays(7));
    outboxRepository
        .deleteOldPublished(cutoff)
        .doOnSuccess(count -> log.info("Cleaned up {} old outbox events", count))
        .doOnError(e -> log.error("Failed to cleanup old outbox events", e))
        .subscribe();
  }
}
