package io.phoenixseal.message.service;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.phoenixseal.contracts.message.RetentionRunResult;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Runs retention deletion for one conversation or for every conversation that has deletable
 * snapshots. Each chunk commits independently, so a failure in one conversation neither rolls
 * back earlier progress nor blocks the remaining conversations.
 */
@Service
@Slf4j
public class RetentionService {

  private final JdbcTemplate jdbc;
  private final RetentionChunkWriter chunkWriter;
  private final MeterRegistry meterRegistry;
  private final int chunkSize;

  /**
   * Wires the retention service to its JDBC template, chunk writer, and meter registry.
   *
   * @param jdbc the JDBC template for database access
   * @param chunkWriter the transactional chunk deleter
   * @param meterRegistry the registry for retention meters
   * @param chunkSize maximum rows deleted per chunk transaction
   */
  public RetentionService(
      JdbcTemplate jdbc,
      RetentionChunkWriter chunkWriter,
      MeterRegistry meterRegistry,
      @Value("${phoenixseal.retention.chunk-size:500}") int chunkSize) {
    if (chunkSize < 1 || chunkSize > 10_000) {
      throw new IllegalArgumentException(
          "retention chunk-size must be between 1 and 10000, was " + chunkSize);
    }
    this.jdbc = jdbc;
    this.chunkWriter = chunkWriter;
    this.meterRegistry = meterRegistry;
    this.chunkSize = chunkSize;
  }

  /**
   * Deletes expired ciphertext in scope and reports the counts.
   *
   * @param conversationId the conversation to clean, or null for every conversation
   * @param correlationId optional correlation ID carried on deletion events
   * @return deleted and failed counts for the run
   */
  public RetentionRunResult run(UUID conversationId, String correlationId) {
    // No per-conversation tags: conversation IDs are unbounded, and tagging every meter with
    // them would mint a new Prometheus time series per conversation forever.
    Timer timer = meterRegistry.timer("retention.worker.run");
    Timer.Sample sample = Timer.start(meterRegistry);
    long[] deletedTotal = {0};
    long failed = 0;
    RuntimeException lastFailure = null;
    log.info(
        "Retention run started scope={} correlationId={}",
        conversationId == null ? "all" : conversationId,
        correlationId);
    try {
      List<UUID> scope;
      try {
        scope = resolveScope(conversationId);
      } catch (RuntimeException e) {
        failed++;
        lastFailure = e;
        meterRegistry.counter("retention.failed.count").increment();
        log.error("Retention scope resolution failed", e);
        scope = List.of();
      }
      for (UUID scoped : scope) {
        try {
          runConversation(scoped, correlationId, deletedTotal);
        } catch (RuntimeException e) {
          failed++;
          lastFailure = e;
          meterRegistry.counter("retention.failed.count").increment();
          log.error("Retention failed for conversation {}", scoped, e);
        }
      }
      if (conversationId != null && lastFailure != null) {
        throw lastFailure;
      }
      return result(conversationId, deletedTotal[0], failed);
    } finally {
      sample.stop(timer);
      log.info(
          "Retention run finished scope={} deleted={} failed={}",
          conversationId == null ? "all" : conversationId,
          deletedTotal[0],
          failed);
    }
  }

  private RetentionRunResult result(UUID conversationId, long deleted, long failed) {
    RetentionRunResult result = new RetentionRunResult();
    result.setConversationId(conversationId);
    result.setDeletedCount(deleted);
    result.setFailedCount(failed);
    return result;
  }

  private List<UUID> resolveScope(UUID conversationId) {
    if (conversationId != null) {
      return List.of(conversationId);
    }
    return jdbc.query(
        "SELECT DISTINCT conversation_id FROM messages"
            + " WHERE retention_type IN ('TIME_BASED', 'MESSAGE_COUNT') ORDER BY conversation_id",
        (rs, rowNum) -> (UUID) rs.getObject("conversation_id"));
  }

  private void runConversation(UUID conversationId, String correlationId, long[] deletedTotal) {
    while (true) {
      RetentionChunkWriter.ChunkResult chunk =
          chunkWriter.deleteTimeBasedChunk(
              conversationId, Instant.now(), chunkSize, correlationId);
      tally(chunk, deletedTotal);
      if (chunk.candidateCount() < chunkSize) {
        break;
      }
    }
    while (true) {
      RetentionChunkWriter.ChunkResult chunk =
          chunkWriter.deleteMessageCountChunk(conversationId, chunkSize, correlationId);
      tally(chunk, deletedTotal);
      if (chunk.candidateCount() < chunkSize) {
        break;
      }
    }
  }

  private void tally(RetentionChunkWriter.ChunkResult chunk, long[] deletedTotal) {
    if (chunk.deletedCount() > 0) {
      meterRegistry.counter("retention.deleted.count").increment(chunk.deletedCount());
      deletedTotal[0] += chunk.deletedCount();
    }
    if (chunk.alreadyDeletedCount() > 0) {
      meterRegistry
          .counter("retention.delete.idempotent")
          .increment(chunk.alreadyDeletedCount());
    }
  }
}
