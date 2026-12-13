package io.phoenixseal.retention.service;

import io.phoenixseal.contracts.message.RetentionRunResult;
import io.phoenixseal.retention.client.MessageServiceClient;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Owns the retention schedule and dispatch. The worker is stateless apart from the last run
 * start instant kept for the restart marker log; a failed run leaves nothing pending behind.
 */
@Service
public class RetentionRunManager {

  private static final Logger log = LoggerFactory.getLogger(RetentionRunManager.class);

  private final MessageServiceClient client;
  private final ExecutorService executor;
  private final boolean schedulingEnabled;

  private volatile Instant lastRunStartedAt;

  /**
   * Wires the manager to its client, executor, and scheduling switch.
   *
   * @param client the message-service retention client
   * @param executor the executor for asynchronous manual runs
   * @param schedulingEnabled whether the daily schedule is active
   */
  public RetentionRunManager(
      MessageServiceClient client,
      ExecutorService executor,
      @Value("${phoenixseal.retention.scheduling-enabled:true}") boolean schedulingEnabled) {
    this.client = client;
    this.executor = executor;
    this.schedulingEnabled = schedulingEnabled;
  }

  /** Runs retention for every conversation on the configured daily schedule (02:00 UTC). */
  @Scheduled(cron = "${phoenixseal.retention.cron:0 0 2 * * *}", zone = "UTC")
  public void scheduledRun() {
    if (!schedulingEnabled) {
      return;
    }
    submitRun(null, "schedule");
  }

  /**
   * Submits a retention run asynchronously and returns its run ID for correlation with the logs.
   *
   * @param conversationId the conversation to clean, or null for every conversation
   * @param trigger what started the run, for logging
   * @return the run ID assigned to the submitted run
   */
  public String submitRun(UUID conversationId, String trigger) {
    String runId = UUID.randomUUID().toString();
    executor.execute(() -> executeRun(runId, conversationId, trigger));
    return runId;
  }

  void executeRun(String runId, UUID conversationId, String trigger) {
    Instant previousRunStartedAt = lastRunStartedAt;
    lastRunStartedAt = Instant.now();
    String scope = conversationId == null ? "all" : conversationId.toString();
    if (previousRunStartedAt != null) {
      log.info(
          "retention.worker.resumed runId={} scope={} previousRunStartedAt={}",
          runId,
          scope,
          previousRunStartedAt);
    }
    log.info("Retention run started runId={} scope={} trigger={}", runId, scope, trigger);
    try {
      RetentionRunResult result = client.runRetention(conversationId, runId);
      if (result.getFailedCount() > 0) {
        log.error(
            "Retention run finished with failures runId={} scope={} deleted={} failed={}",
            runId,
            scope,
            result.getDeletedCount(),
            result.getFailedCount());
        return;
      }
      log.info(
          "Retention run finished runId={} scope={} deleted={} failed={}",
          runId,
          scope,
          result.getDeletedCount(),
          result.getFailedCount());
    } catch (RuntimeException e) {
      log.error("Retention run failed runId={} scope={} trigger={}", runId, scope, trigger, e);
    }
  }
}
