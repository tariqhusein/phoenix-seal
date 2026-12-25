package io.phoenixseal.message.service;

import com.fasterxml.jackson.core.type.TypeReference;
import io.phoenixseal.common.web.RequestRejectedException;
import io.phoenixseal.contracts.message.EnvelopeView;
import io.phoenixseal.contracts.message.MessagePage;
import io.phoenixseal.contracts.message.MessageView;
import io.phoenixseal.message.repository.ConversationMemberRefRepository;
import io.phoenixseal.message.repository.ConversationRefRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads keyset-paged history and performs the optional long-poll wait. */
@Service
public class HistoryService {

  private static final Logger LOG = LoggerFactory.getLogger(HistoryService.class);

  private static final TypeReference<List<EnvelopeView>> ENVELOPES_TYPE = new TypeReference<>() {};

  private final JdbcTemplate jdbc;
  private final ConversationRefRepository conversations;
  private final ConversationMemberRefRepository members;
  private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

  /** Wires the history query to its repositories and JSON mapper. */
  public HistoryService(
      JdbcTemplate jdbc,
      ConversationRefRepository conversations,
      ConversationMemberRefRepository members,
      com.fasterxml.jackson.databind.ObjectMapper objectMapper) {
    this.jdbc = jdbc;
    this.conversations = conversations;
    this.members = members;
    this.objectMapper = objectMapper;
  }

  /**
   * Returns one ascending page of messages, awaiting new rows until {@code wait} seconds elapse
   * when long-polling. Only the caller device's own envelope is included.
   */
  @Transactional(readOnly = true)
  public MessagePage history(
      UUID conversationId,
      UUID senderUserId,
      UUID senderDeviceId,
      Long beforeSeq,
      Long afterSeq,
      Integer wait,
      Integer limit) {
    if (!conversations.existsById(conversationId)) {
      throw new RequestRejectedException(404, "not-found", "Unknown conversation", null);
    }
    if (!members.existsByConversationIdAndUserId(conversationId, senderUserId)) {
      throw new RequestRejectedException(
          403, "forbidden", "Caller is not a member of the conversation", null);
    }

    int fetchSize = limit + 1;
    List<MessageRow> page = new ArrayList<>();
    boolean hasMore;

    if (beforeSeq != null) {
      page = queryMessages(conversationId, null, beforeSeq, fetchSize, true);
      hasMore = page.size() > limit;
      if (hasMore) {
        // Rows are ascending (oldest-to-newest below cursor); keep the newest `limit`.
        page = page.subList(Math.max(0, page.size() - limit), page.size());
      }
    } else if (afterSeq != null) {
      if (wait != null && wait > 0) {
        long deadline = System.currentTimeMillis() + wait * 1000L;
        for (; ; ) {
          if (Thread.interrupted()) {
            break;
          }
          page = queryMessages(conversationId, afterSeq, null, fetchSize, false);
          if (!page.isEmpty() || System.currentTimeMillis() >= deadline) {
            break;
          }
          sleepOneSecond();
        }
      } else {
        page = queryMessages(conversationId, afterSeq, null, fetchSize, false);
      }
      hasMore = page.size() > limit;
      if (hasMore) {
        page = page.subList(0, limit);
      }
    } else {
      page = queryNewest(conversationId, fetchSize);
      hasMore = page.size() > limit;
      if (hasMore) {
        // Rows are ascending (oldest-to-newest among newest fetchSize); keep newest limit.
        page = page.subList(Math.max(0, page.size() - limit), page.size());
      }
    }

    List<MessageView> views = new ArrayList<>(page.size());
    for (MessageRow row : page) {
      views.add(toView(row, senderDeviceId));
    }

    MessagePage response = new MessagePage();
    response.setConversationId(conversationId);
    response.setMessages(views);
    response.setHasMore(hasMore);
    if (views.isEmpty()) {
      response.setNextBeforeSeq(null);
      response.setNextAfterSeq(afterSeq == null ? null : afterSeq.longValue());
    } else {
      response.setNextBeforeSeq(views.get(0).getSeq());
      response.setNextAfterSeq(views.get(views.size() - 1).getSeq());
    }
    return response;
  }

  private List<MessageRow> queryMessages(
      UUID conversationId, Long afterSeq, Long beforeSeq, int limit, boolean descending) {
    String sql =
        """
        SELECT m.message_id, m.seq, m.sender_user_id, m.sender_device_id, m.client_message_id,
               m.content_type, m.created_at, m.envelopes::text AS envelopes_json,
               m.media_id
          FROM messages m
         WHERE m.conversation_id = ?
           AND (?::bigint IS NULL OR m.seq > ?::bigint)
           AND (?::bigint IS NULL OR m.seq < ?::bigint)
         ORDER BY CASE WHEN ? THEN m.seq END DESC NULLS LAST,
                  CASE WHEN ? THEN m.seq END ASC NULLS LAST
         LIMIT ?\
        """
            .formatted();
    List<MessageRow> rows =
        jdbc.query(
            sql,
            new Object[] {conversationId, afterSeq, afterSeq, beforeSeq, beforeSeq,
                descending, descending, limit},
            MESSAGE_ROW_MAPPER);
    if (descending) {
      java.util.Collections.reverse(rows);
    }
    return rows;
  }

  private List<MessageRow> queryNewest(UUID conversationId, int limit) {
    String sql =
        """
        SELECT m.message_id, m.seq, m.sender_user_id, m.sender_device_id, m.client_message_id,
               m.content_type, m.created_at, m.envelopes::text AS envelopes_json,
               m.media_id
          FROM messages m
         WHERE m.conversation_id = ?
         ORDER BY m.seq DESC
         LIMIT ?\
        """;
    List<MessageRow> rows =
        jdbc.query(sql, new Object[] {conversationId, limit}, MESSAGE_ROW_MAPPER);
    java.util.Collections.reverse(rows);
    return rows;
  }

  private MessageView toView(MessageRow row, UUID callerDeviceId) {
    MessageView view = new MessageView();
    view.setMessageId(row.messageId());
    view.setSeq(row.seq());
    view.setSenderUserId(row.senderUserId());
    view.setSenderDeviceId(row.senderDeviceId());
    view.setClientMessageId(row.clientMessageId());
    view.setContentType(row.contentType());
    view.setMediaId(row.mediaId());
    view.setCreatedAt(SendService.format(row.createdAt()));
    EnvelopeView own = null;
    if (row.envelopesJson() != null && !row.envelopesJson().isBlank()) {
      try {
        List<EnvelopeView> envelopes = objectMapper.readValue(row.envelopesJson(), ENVELOPES_TYPE);
        for (EnvelopeView envelope : envelopes) {
          if (callerDeviceId != null && callerDeviceId.equals(envelope.getRecipientDeviceId())) {
            own = envelope;
            break;
          }
        }
      } catch (Exception e) {
        LOG.debug("Malformed envelope JSON for message {}", row.messageId(), e);
        // keep envelope null rather than failing a page on a malformed envelope
      }
    }
    view.setEnvelope(own);
    return view;
  }

  private static UUID mediaId(String value) {
    return value == null ? null : UUID.fromString(value);
  }

  private static void sleepOneSecond() {
    try {
      Thread.sleep(1000);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private record MessageRow(
      UUID messageId,
      Long seq,
      UUID senderUserId,
      UUID senderDeviceId,
      String clientMessageId,
      String contentType,
      Instant createdAt,
      String envelopesJson,
      UUID mediaId) {}

  private static final RowMapper<MessageRow> MESSAGE_ROW_MAPPER =
      (rs, rowNum) ->
          new MessageRow(
              UUID.fromString(rs.getString("message_id")),
              rs.getLong("seq"),
              UUID.fromString(rs.getString("sender_user_id")),
              UUID.fromString(rs.getString("sender_device_id")),
              rs.getString("client_message_id"),
              rs.getString("content_type"),
              ((java.sql.Timestamp) rs.getObject("created_at")).toInstant(),
              rs.getString("envelopes_json"),
              mediaId(rs.getString("media_id")));
}
