package io.phoenixseal.message.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.contracts.event.EventEnvelope;
import io.phoenixseal.contracts.event.MessageDeletedV1;
import java.sql.Array;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.core.RowMapper;

/** The writer is exercised end to end against a real database in the integration test. */
class RetentionChunkWriterTest {

  private JdbcTemplate jdbc;
  private OutboxRelay outboxRelay;
  private RetentionChunkWriter writer;

  private static final UUID CONVERSATION_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000001");

  @BeforeEach
  void setUp() {
    jdbc = mock(JdbcTemplate.class);
    outboxRelay = mock(OutboxRelay.class);
    writer = new RetentionChunkWriter(jdbc, new ObjectMapper(), outboxRelay);
  }

  @Test
  void deleteTimeBasedChunk_deletesCandidatesAndEmitsOneEventPerRow() {
    UUID first = UUID.randomUUID();
    UUID second = UUID.randomUUID();
    stubSelect(List.of(Map.entry(first, 100L), Map.entry(second, 101L)));
    stubDelete(List.of(Map.entry(first, 100L), Map.entry(second, 101L)));

    RetentionChunkWriter.ChunkResult result =
        writer.deleteTimeBasedChunk(CONVERSATION_ID, Instant.now(), 500, "corr-1");

    assertThat(result.deletedCount()).isEqualTo(2);
    assertThat(result.candidateCount()).isEqualTo(2);
    assertThat(result.alreadyDeletedCount()).isZero();

    ArgumentCaptor<EventEnvelope<?>> captor = ArgumentCaptor.forClass(EventEnvelope.class);
    verify(outboxRelay, times(2)).insert(captor.capture(), any(String.class));
    assertThat(captor.getAllValues()).hasSize(2);
    assertThat(captor.getAllValues().get(0).getEventId())
        .isNotEqualTo(captor.getAllValues().get(1).getEventId());
    assertThat(captor.getAllValues().get(0).getType()).isEqualTo("message.deleted");
    assertThat(captor.getAllValues().get(0).getVersion()).isEqualTo(1);
    assertThat(captor.getAllValues().get(0).getConversationId())
        .isEqualTo(CONVERSATION_ID.toString());

    MessageDeletedV1 payload = (MessageDeletedV1) captor.getAllValues().get(0).getPayload();
    assertThat(payload.getConversationId()).isEqualTo(CONVERSATION_ID.toString());
    assertThat(payload.getMessageSeq()).isEqualTo(100L);
    assertThat(payload.getReason()).isEqualTo("RETENTION_EXPIRED");
    assertThat(payload.getDeletedAt()).isNotBlank();
    assertThat(payload.getMediaId()).isNull();
  }

  @Test
  void deleteTimeBasedChunk_carriesMediaIdWhenMessageReferencedMedia() throws Exception {
    UUID messageId = UUID.randomUUID();
    UUID mediaId = UUID.randomUUID();
    when(jdbc.query(contains("SELECT"), isA(RowMapper.class), any(), any(), any()))
        .thenAnswer(inv -> mapRowWithMedia(inv.getArgument(1), messageId, 100L, mediaId));
    when(jdbc.query(any(PreparedStatementCreator.class), isA(RowMapper.class)))
        .thenAnswer(
            invocation -> {
              RowMapper<?> mapper = invocation.getArgument(1);
              return mapRowWithMedia(mapper, messageId, 100L, mediaId);
            });

    RetentionChunkWriter.ChunkResult result =
        writer.deleteTimeBasedChunk(CONVERSATION_ID, Instant.now(), 500, "corr-1");

    assertThat(result.deletedCount()).isEqualTo(1);
    ArgumentCaptor<EventEnvelope<?>> captor = ArgumentCaptor.forClass(EventEnvelope.class);
    verify(outboxRelay).insert(captor.capture(), any(String.class));
    MessageDeletedV1 payload = (MessageDeletedV1) captor.getValue().getPayload();
    assertThat(payload.getMediaId()).isEqualTo(mediaId.toString());
  }

  @Test
  void deleteTimeBasedChunk_concurrentDelete_emitsOnlyForRowsActuallyDeleted() {
    UUID first = UUID.randomUUID();
    UUID second = UUID.randomUUID();
    stubSelect(List.of(Map.entry(first, 100L), Map.entry(second, 101L)));
    stubDelete(List.of(Map.entry(second, 101L)));

    RetentionChunkWriter.ChunkResult result =
        writer.deleteTimeBasedChunk(CONVERSATION_ID, Instant.now(), 500, null);

    assertThat(result.deletedCount()).isEqualTo(1);
    assertThat(result.candidateCount()).isEqualTo(2);
    assertThat(result.alreadyDeletedCount()).isEqualTo(1);
    verify(outboxRelay, times(1)).insert(any(EventEnvelope.class), any(String.class));
  }

  @Test
  void deleteTimeBasedChunk_noCandidates_skipsDeleteAndEvents() {
    stubSelect(List.of());

    RetentionChunkWriter.ChunkResult result =
        writer.deleteTimeBasedChunk(CONVERSATION_ID, Instant.now(), 500, "corr-1");

    assertThat(result.deletedCount()).isZero();
    assertThat(result.candidateCount()).isZero();
    verify(outboxRelay, never()).insert(any(EventEnvelope.class), any(String.class));
  }

  @Test
  void deleteMessageCountChunk_deletesCandidatesAndEmits() {
    UUID first = UUID.randomUUID();
    stubSelect(List.of(Map.entry(first, 1L)));
    stubDelete(List.of(Map.entry(first, 1L)));

    RetentionChunkWriter.ChunkResult result =
        writer.deleteMessageCountChunk(CONVERSATION_ID, 500, "corr-1");

    assertThat(result.deletedCount()).isEqualTo(1);
    assertThat(result.candidateCount()).isEqualTo(1);
    verify(outboxRelay, times(1)).insert(any(EventEnvelope.class), any(String.class));
  }

  @SuppressWarnings("unchecked")
  private void stubSelect(List<Map.Entry<UUID, Long>> specs) {
    when(jdbc.query(contains("SELECT"), isA(RowMapper.class), any(), any(), any()))
        .thenAnswer(mappingAnswer(specs));
    when(jdbc.query(contains("SELECT"), isA(RowMapper.class), any(), any()))
        .thenAnswer(mappingAnswer(specs));
  }

  @SuppressWarnings("unchecked")
  private void stubDelete(List<Map.Entry<UUID, Long>> specs) {
    when(jdbc.query(any(PreparedStatementCreator.class), isA(RowMapper.class)))
        .thenAnswer(
            invocation -> {
              PreparedStatementCreator creator = invocation.getArgument(0);
              Connection connection = mock(Connection.class);
              PreparedStatement statement = mock(PreparedStatement.class);
              when(connection.prepareStatement(anyString())).thenReturn(statement);
              when(connection.createArrayOf(eq("uuid"), any())).thenReturn(mock(Array.class));
              creator.createPreparedStatement(connection);
              verify(statement).setArray(eq(1), any(Array.class));
              RowMapper<?> mapper = invocation.getArgument(1);
              return mapRows(mapper, specs);
            });
  }

  private Answer<List<Object>> mappingAnswer(List<Map.Entry<UUID, Long>> specs) {
    return (Answer<List<Object>>)
        (InvocationOnMock invocation) -> {
          RowMapper<?> mapper = invocation.getArgument(1);
          return mapRows(mapper, specs);
        };
  }

  private List<Object> mapRowWithMedia(
      RowMapper<?> mapper, UUID messageId, long seq, UUID mediaId) throws Exception {
    ResultSet rs = mock(ResultSet.class);
    when(rs.getObject("message_id")).thenReturn(messageId);
    when(rs.getLong("seq")).thenReturn(seq);
    when(rs.getObject("media_id")).thenReturn(mediaId);
    return List.of(mapper.mapRow(rs, 0));
  }

  private List<Object> mapRows(RowMapper<?> mapper, List<Map.Entry<UUID, Long>> specs)
      throws Exception {
    List<Object> rows = new ArrayList<>();
    for (Map.Entry<UUID, Long> spec : specs) {
      ResultSet rs = mock(ResultSet.class);
      when(rs.getObject("message_id")).thenReturn(spec.getKey());
      when(rs.getLong("seq")).thenReturn(spec.getValue());
      rows.add(mapper.mapRow(rs, 0));
    }
    return rows;
  }

}
