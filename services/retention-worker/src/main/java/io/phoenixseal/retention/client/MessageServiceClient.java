package io.phoenixseal.retention.client;

import io.phoenixseal.contracts.message.RetentionRunRequest;
import io.phoenixseal.contracts.message.RetentionRunResult;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Triggers retention runs inside message-service. Transient failures (broker or database down
 * making message-service return 5xx, or the service being unreachable) retry with exponential
 * backoff; a 4xx rejection is a caller error and is never retried.
 */
@Component
public class MessageServiceClient {

  private static final Logger log = LoggerFactory.getLogger(MessageServiceClient.class);
  private static final int MAX_ATTEMPTS = 3;

  private final RestClient restClient;
  private final long initialBackoffMillis;

  /**
   * Wires the client to its REST client and retry backoff.
   *
   * @param restClient the REST client rooted at message-service
   * @param initialBackoffMillis delay before the first retry, doubled on each attempt
   */
  public MessageServiceClient(
      RestClient restClient,
      @Value("${phoenixseal.retention.retry-initial-delay-ms:500}") long initialBackoffMillis) {
    this.restClient = restClient;
    this.initialBackoffMillis = Math.max(0L, Math.min(initialBackoffMillis, 60_000L));
  }

  /**
   * Runs retention deletion in message-service, retrying transient failures.
   *
   * @param conversationId the conversation to clean, or null for every conversation
   * @param correlationId correlation ID carried to message-service and its deletion events
   * @return the counts reported by message-service
   */
  public RetentionRunResult runRetention(UUID conversationId, String correlationId) {
    RetentionRunRequest request = new RetentionRunRequest();
    request.setConversationId(conversationId);
    String effectiveCorrelationId =
        correlationId == null ? UUID.randomUUID().toString() : correlationId;
    RuntimeException lastFailure = null;
    for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
      try {
        RetentionRunResult result =
            restClient
                .post()
                .uri("/internal/retention/run")
                .header("X-Correlation-ID", effectiveCorrelationId)
                .body(request)
                .retrieve()
                .toEntity(RetentionRunResult.class)
                .getBody();
        if (result == null) {
          throw new ResourceAccessException("message-service returned an empty retention result");
        }
        if (result.getFailedCount() > 0) {
          // Partial progress is committed and deletion is idempotent, so re-running the whole
          // scope is safe and lets transient per-conversation failures heal without waiting
          // for the next daily run.
          lastFailure =
              new IllegalStateException(
                  "message-service retention run reported failedCount=" + result.getFailedCount());
          if (attempt == MAX_ATTEMPTS) {
            break;
          }
          long backoff = initialBackoffMillis * (1L << (attempt - 1));
          log.warn(
              "message-service retention run attempt {} reported failures, retrying in {} ms",
              attempt,
              backoff);
          sleep(backoff);
          continue;
        }
        return result;
      } catch (HttpClientErrorException e) {
        throw new IllegalStateException(
            "message-service rejected retention run with status " + e.getStatusCode(), e);
      } catch (RestClientException e) {
        lastFailure = e;
        if (attempt == MAX_ATTEMPTS) {
          break;
        }
        long backoff = initialBackoffMillis * (1L << (attempt - 1));
        log.warn(
            "message-service retention run attempt {} failed, retrying in {} ms: {}",
            attempt,
            backoff,
            e.getClass().getSimpleName());
        sleep(backoff);
      }
    }
    throw new IllegalStateException(
        "message-service retention run failed after retries", lastFailure);
  }

  private static void sleep(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while backing off before retention retry", e);
    }
  }
}
