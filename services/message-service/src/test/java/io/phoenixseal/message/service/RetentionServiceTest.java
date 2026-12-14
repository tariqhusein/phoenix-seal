package io.phoenixseal.message.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.phoenixseal.contracts.message.RetentionRunResult;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class RetentionServiceTest {

  private JdbcTemplate jdbc;
  private RetentionChunkWriter chunkWriter;
  private SimpleMeterRegistry meterRegistry;
  private RetentionService service;

  private static final UUID CONVERSATION_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000001");
  private static final UUID OTHER_CONVERSATION_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000002");

  @BeforeEach
  void setUp() {
    jdbc = mock(JdbcTemplate.class);
    chunkWriter = mock(RetentionChunkWriter.class);
    meterRegistry = new SimpleMeterRegistry();
    service = new RetentionService(jdbc, chunkWriter, meterRegistry, 500);
  }

  @Test
  void run_singleConversation_talliesBothPoliciesAndMeters() {
    when(chunkWriter.deleteTimeBasedChunk(
            eq(CONVERSATION_ID), any(Instant.class), eq(500), eq("corr-1")))
        .thenReturn(new RetentionChunkWriter.ChunkResult(2, 2, 0));
    when(chunkWriter.deleteMessageCountChunk(eq(CONVERSATION_ID), eq(500), eq("corr-1")))
        .thenReturn(new RetentionChunkWriter.ChunkResult(1, 3, 2));

    RetentionRunResult result = service.run(CONVERSATION_ID, "corr-1");

    assertThat(result.getConversationId()).isEqualTo(CONVERSATION_ID);
    assertThat(result.getDeletedCount()).isEqualTo(3);
    assertThat(result.getFailedCount()).isZero();
    assertThat(meterRegistry.get("retention.deleted.count").counter().count()).isEqualTo(3.0);
    assertThat(meterRegistry.get("retention.delete.idempotent").counter().count())
        .isEqualTo(2.0);
    assertThat(meterRegistry.get("retention.worker.run").timer().count()).isEqualTo(1);
  }

  @Test
  void run_singleConversationChunkFailure_propagatesAndMetersFailure() {
    when(chunkWriter.deleteTimeBasedChunk(
            eq(CONVERSATION_ID), any(Instant.class), eq(500), any()))
        .thenThrow(new RuntimeException("db down"));

    assertThatThrownBy(() -> service.run(CONVERSATION_ID, "corr-1"))
        .isInstanceOf(RuntimeException.class)
        .hasMessage("db down");

    assertThat(meterRegistry.get("retention.failed.count").counter().count()).isEqualTo(1.0);
  }

  @Test
  void run_allConversations_oneFailureDoesNotBlockOthers() {
    when(jdbc.query(anyString(), isA(RowMapper.class)))
        .thenReturn(List.of(CONVERSATION_ID, OTHER_CONVERSATION_ID));
    when(chunkWriter.deleteTimeBasedChunk(eq(CONVERSATION_ID), any(Instant.class), anyInt(), any()))
        .thenReturn(new RetentionChunkWriter.ChunkResult(4, 4, 0));
    when(chunkWriter.deleteMessageCountChunk(eq(CONVERSATION_ID), anyInt(), any()))
        .thenReturn(new RetentionChunkWriter.ChunkResult(0, 0, 0));
    when(chunkWriter.deleteTimeBasedChunk(
            eq(OTHER_CONVERSATION_ID), any(Instant.class), anyInt(), any()))
        .thenThrow(new RuntimeException("db down"));

    RetentionRunResult result = service.run(null, "corr-1");

    assertThat(result.getConversationId()).isNull();
    assertThat(result.getDeletedCount()).isEqualTo(4);
    assertThat(result.getFailedCount()).isEqualTo(1);
  }

  @Test
  void run_chunkLoopContinuesWhileChunksAreFull() {
    when(chunkWriter.deleteTimeBasedChunk(
            eq(CONVERSATION_ID), any(Instant.class), eq(500), any()))
        .thenReturn(
            new RetentionChunkWriter.ChunkResult(500, 500, 0),
            new RetentionChunkWriter.ChunkResult(3, 3, 0));
    when(chunkWriter.deleteMessageCountChunk(eq(CONVERSATION_ID), eq(500), any()))
        .thenReturn(new RetentionChunkWriter.ChunkResult(0, 0, 0));

    RetentionRunResult result = service.run(CONVERSATION_ID, "corr-1");

    assertThat(result.getDeletedCount()).isEqualTo(503);
  }

  @Test
  void run_messageCountChunkLoopContinuesWhileChunksAreFull() {
    when(chunkWriter.deleteTimeBasedChunk(
            eq(CONVERSATION_ID), any(Instant.class), eq(500), any()))
        .thenReturn(new RetentionChunkWriter.ChunkResult(0, 0, 0));
    when(chunkWriter.deleteMessageCountChunk(eq(CONVERSATION_ID), eq(500), any()))
        .thenReturn(
            new RetentionChunkWriter.ChunkResult(500, 500, 0),
            new RetentionChunkWriter.ChunkResult(3, 3, 0));

    RetentionRunResult result = service.run(CONVERSATION_ID, "corr-1");

    assertThat(result.getDeletedCount()).isEqualTo(503);
  }

  @Test
  void run_allConversations_partialProgressCountedWhenLaterChunkFails() {
    when(jdbc.query(anyString(), isA(RowMapper.class))).thenReturn(List.of(CONVERSATION_ID));
    when(chunkWriter.deleteTimeBasedChunk(
            eq(CONVERSATION_ID), any(Instant.class), eq(500), any()))
        .thenReturn(new RetentionChunkWriter.ChunkResult(2, 2, 0));
    when(chunkWriter.deleteMessageCountChunk(eq(CONVERSATION_ID), eq(500), any()))
        .thenThrow(new RuntimeException("db down"));

    RetentionRunResult result = service.run(null, "corr-1");

    assertThat(result.getDeletedCount()).isEqualTo(2);
    assertThat(result.getFailedCount()).isEqualTo(1);
  }

  @Test
  void constructor_rejectsZeroNegativeAndOversizedChunkSize() {
    assertThatThrownBy(() -> new RetentionService(jdbc, chunkWriter, meterRegistry, 0))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new RetentionService(jdbc, chunkWriter, meterRegistry, -1))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new RetentionService(jdbc, chunkWriter, meterRegistry, 10_001))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
