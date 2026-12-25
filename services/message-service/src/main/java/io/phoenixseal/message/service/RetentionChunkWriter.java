package io.phoenixseal.message.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.contracts.event.EventEnvelope;
import io.phoenixseal.contracts.event.MessageDeletedV1;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Deletes one chunk of expired messages and writes the matching {@code message.deleted} outbox
 * rows in the same transaction. A crash rolls both back, so a re-run deletes and announces
 * exactly once; only rows this transaction actually deleted (via {@code DELETE ... RETURNING})
 * get an event, which keeps overlapping runs from double-emitting.
 *
 * <p>Per story 4.2 (deletion linkage, Option A): the {@code message.deleted.v1} payload carries
 * the message's optional {@code mediaId} so the Media Service can remove the blob and its
 * metadata row idempotently.
 */
@Service
public class RetentionChunkWriter {

  private final JdbcTemplate jdbc;
  private final ObjectMapper objectMapper;
  private final OutboxRelay outboxRelay;

  /**
   * Wires the chunk writer to its JDBC template, JSON mapper, and outbox relay.
   *
   * @param jdbc the JDBC template for database access
   * @param objectMapper the JSON mapper
   * @param outboxRelay the outbox relay used to stage deletion events
   */
  public RetentionChunkWriter(
      JdbcTemplate jdbc, ObjectMapper objectMapper, OutboxRelay outboxRelay) {
    this.jdbc = jdbc;
    this.objectMapper = objectMapper;
    this.outboxRelay = outboxRelay;
  }

  /**
   * Deletes up to {@code chunkSize} TIME_BASED messages whose anchor plus TTL is before {@code
   * now}.
   *
   * @param conversationId the conversation to scan
   * @param now the retention evaluation instant
   * @param chunkSize maximum rows deleted by this chunk
   * @param correlationId optional correlation ID carried on the events
   * @return what this chunk found and deleted
   */
  @Transactional
  public ChunkResult deleteTimeBasedChunk(
      UUID conversationId, Instant now, int chunkSize, String correlationId) {
    List<Candidate> candidates =
        jdbc.query(
            "SELECT message_id, seq, media_id FROM messages WHERE conversation_id = ?"
                + " AND retention_type = 'TIME_BASED' AND retention_ttl_days > 0"
                + " AND created_at + (retention_ttl_days * INTERVAL '1 day') < ?"
                + " ORDER BY created_at ASC, seq ASC LIMIT ?",
            (rs, rowNum) ->
                new Candidate(
                    (UUID) rs.getObject("message_id"),
                    rs.getLong("seq"),
                    (UUID) rs.getObject("media_id")),
            conversationId,
            Timestamp.from(now),
            chunkSize);
    int deleted = deleteCandidates(conversationId, candidates, now, correlationId);
    return new ChunkResult(deleted, candidates.size(), candidates.size() - deleted);
  }

  /**
   * Deletes up to {@code chunkSize} MESSAGE_COUNT messages beyond the latest {@code
   * maxMessages} of their snapshot generation.
   *
   * @param conversationId the conversation to scan
   * @param chunkSize maximum rows deleted by this chunk
   * @param correlationId optional correlation ID carried on the events
   * @return what this chunk found and deleted
   */
  @Transactional
  public ChunkResult deleteMessageCountChunk(
      UUID conversationId, int chunkSize, String correlationId) {
    String sql =
        "SELECT message_id, seq, media_id FROM ("
            + " SELECT message_id, seq, media_id, retention_max_messages,"
            + " ROW_NUMBER() OVER (PARTITION BY retention_max_messages, retention_policy_from"
            + " ORDER BY seq DESC) AS rn"
            + " FROM messages WHERE conversation_id = ?"
            + " AND retention_type = 'MESSAGE_COUNT' AND retention_max_messages > 0"
            + ") ranked WHERE rn > retention_max_messages ORDER BY seq ASC LIMIT ?";
    List<Candidate> candidates =
        jdbc.query(
            sql,
            (rs, rowNum) ->
                new Candidate(
                    (UUID) rs.getObject("message_id"),
                    rs.getLong("seq"),
                    (UUID) rs.getObject("media_id")),
            conversationId,
            chunkSize);
    int deleted = deleteCandidates(conversationId, candidates, Instant.now(), correlationId);
    return new ChunkResult(deleted, candidates.size(), candidates.size() - deleted);
  }

  private int deleteCandidates(
      UUID conversationId, List<Candidate> candidates, Instant deletedAt, String correlationId) {
    if (candidates.isEmpty()) {
      return 0;
    }
    UUID[] messageIds =
        candidates.stream().map(Candidate::messageId).toArray(UUID[]::new);
    List<Candidate> deleted =
        jdbc.query(
            connection -> {
              java.sql.PreparedStatement statement =
                  connection.prepareStatement(
                      "DELETE FROM messages WHERE message_id = ANY(?::uuid[])"
                          + " RETURNING message_id, seq, media_id");
              statement.setArray(1, connection.createArrayOf("uuid", messageIds));
              return statement;
            },
            (rs, rowNum) ->
                new Candidate(
                    (UUID) rs.getObject("message_id"),
                    rs.getLong("seq"),
                    (UUID) rs.getObject("media_id")));
    for (Candidate candidate : deleted) {
      insertDeletedEvent(conversationId, candidate, deletedAt, correlationId);
    }
    return deleted.size();
  }

  private void insertDeletedEvent(
      UUID conversationId, Candidate candidate, Instant deletedAt, String correlationId) {
    MessageDeletedV1 payload = new MessageDeletedV1();
    payload.setConversationId(conversationId.toString());
    payload.setMessageSeq(candidate.seq());
    payload.setDeletedAt(SendService.format(deletedAt));
    payload.setReason("RETENTION_EXPIRED");
    // Deletion linkage: carry the message's mediaId (additive; null for text-only messages).
    if (candidate.mediaId() != null) {
      payload.setMediaId(candidate.mediaId().toString());
    }

    EventEnvelope<MessageDeletedV1> envelope = EventEnvelope.of(payload);
    String deterministicId =
        UUID.nameUUIDFromBytes(
                ("message.deleted:" + candidate.messageId())
                    .getBytes(StandardCharsets.UTF_8))
            .toString();
    envelope.setEventId(deterministicId);
    envelope.setType("message.deleted");
    envelope.setVersion(1);
    envelope.setOccurredAt(SendService.format(deletedAt));
    envelope.setProducer("message-service");
    envelope.setCorrelationId(correlationId);
    envelope.setConversationId(conversationId.toString());

    String headers = "{}";
    if (correlationId != null && !correlationId.isBlank()) {
      try {
        headers = objectMapper.writeValueAsString(Map.of("correlationId", correlationId));
      } catch (JsonProcessingException e) {
        headers = "{}";
      }
    }
    outboxRelay.insert(envelope, headers);
  }

  private record Candidate(UUID messageId, long seq, UUID mediaId) {}

  /**
   * Outcome of one retention chunk.
   *
   * @param deletedCount rows this chunk deleted and announced
   * @param candidateCount rows this chunk selected
   * @param alreadyDeletedCount selected rows a concurrent run had already deleted
   */
  public record ChunkResult(long deletedCount, long candidateCount, long alreadyDeletedCount) {}
}
