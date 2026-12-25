package io.phoenixseal.message.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import io.phoenixseal.common.web.RequestRejectedException;
import io.phoenixseal.contracts.event.EventEnvelope;
import io.phoenixseal.contracts.event.MessageCreatedV1;
import io.phoenixseal.contracts.message.Envelope;
import io.phoenixseal.contracts.message.SendMessageRequest;
import io.phoenixseal.contracts.problem.ProblemField;
import io.phoenixseal.message.client.MediaServiceClient;
import io.phoenixseal.message.domain.ConversationRetentionPolicy;
import io.phoenixseal.message.repository.ConversationMemberRefRepository;
import io.phoenixseal.message.repository.ConversationRefRepository;
import io.phoenixseal.message.repository.ConversationRetentionPolicyRepository;
import io.phoenixseal.message.repository.ConversationSequencesRepository;
import io.phoenixseal.message.repository.MessageRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.postgresql.util.PSQLException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Validates and stores a send in one transaction: seq, message row, and outbox row. */
@Service
public class SendService {

  private static final int MAX_BODY_BYTES = 4_194_304;
  private static final int MAX_CIPHERTEXT_BYTES = 16_384;
  private static final int MAX_KEY_METADATA_BYTES = 1_024;

  private final ConversationRefRepository conversations;
  private final ConversationMemberRefRepository members;
  private final ConversationSequencesRepository sequences;
  private final MessageRepository messages;
  private final ConversationRetentionPolicyRepository retentionPolicies;
  private final JdbcTemplate jdbc;
  private final ObjectMapper objectMapper;
  private final IdempotencyHandler idempotency;
  private final MediaServiceClient mediaClient;

  /** Wires the send path to its repositories, JSON mapper, idempotency and media client. */
  public SendService(
      ConversationRefRepository conversations,
      ConversationMemberRefRepository members,
      ConversationSequencesRepository sequences,
      MessageRepository messages,
      ConversationRetentionPolicyRepository retentionPolicies,
      JdbcTemplate jdbc,
      ObjectMapper objectMapper,
      IdempotencyHandler idempotency,
      MediaServiceClient mediaClient) {
    this.conversations = conversations;
    this.members = members;
    this.sequences = sequences;
    this.messages = messages;
    this.retentionPolicies = retentionPolicies;
    this.jdbc = jdbc;
    this.objectMapper = objectMapper;
    this.idempotency = idempotency;
    this.mediaClient = mediaClient;
  }

  /**
   * Stores a message and its outbox row, allocating the conversation's next {@code seq} in the same
   * transaction. A replayed body returns the original result; a different body conflicts.
   *
   * @throws RequestRejectedException when validation, membership, or idempotency fails
   */
  @Transactional
  public SendResult send(
      SendMessageRequest request, UUID senderUserId, UUID senderDeviceId, String correlationId) {
    List<ProblemField> errors = validate(request);
    if (!errors.isEmpty()) {
      throw new RequestRejectedException(
          400, "validation-failed", "The request body is not acceptable", errors);
    }

    UUID conversationId = request.getConversationId();
    if (!conversations.existsById(conversationId)) {
      throw new RequestRejectedException(404, "not-found", "Unknown conversation", null);
    }
    if (!members.existsByConversationIdAndUserId(conversationId, senderUserId)) {
      throw new RequestRejectedException(
          403, "forbidden", "Caller is not a member of the conversation", null);
    }

    final UUID mediaId = parseMediaId(request.getMediaId());
    if (mediaId != null) {
      MediaServiceClient.MediaInfo media =
          mediaClient
              .findConfirmedMedia(mediaId)
              .orElseThrow(
                  () -> new RequestRejectedException(404, "not-found", "Unknown media", null));
      if (!conversationId.equals(media.conversationId())) {
        throw new RequestRejectedException(404, "not-found", "Unknown media", null);
      }
    }

    Long seq = sequences.incrementSeq(conversationId);
    if (seq == null) {
      throw new RequestRejectedException(404, "not-found", "Unknown conversation", null);
    }

    String requestHash;
    try {
      requestHash = canonicalHash(request, mediaId);
    } catch (Exception e) {
      throw new RequestRejectedException(
          400, "validation-failed", "The request body is not acceptable", List.of());
    }
    final String clientMessageId = request.getClientMessageId();

    final UUID messageId = UUID.randomUUID();
    final String envelopesJson;
    try {
      envelopesJson = objectMapper.writeValueAsString(request.getEnvelopes());
    } catch (JsonProcessingException e) {
      throw new RequestRejectedException(
          400, "validation-failed", "The request body is not acceptable", List.of());
    }
    if (envelopesJson.getBytes(StandardCharsets.UTF_8).length > MAX_BODY_BYTES) {
      throw new RequestRejectedException(
          413, "payload-too-large", "envelopes exceed 4194304 bytes", null);
    }

    Instant createdAt;
    final ConversationRetentionPolicy snapshot = snapshotFor(conversationId);
    try {
      KeyHolder keyHolder = new GeneratedKeyHolder();
      jdbc.update(
          connection -> {
            java.sql.PreparedStatement ps =
                connection.prepareStatement(
                    "INSERT INTO messages (message_id, conversation_id, seq, sender_user_id,"
                        + " sender_device_id, client_message_id, content_type, envelopes,"
                        + " media_id, request_hash, retention_type, retention_ttl_days,"
                        + " retention_max_messages, retention_policy_from)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?, ?, ?)"
                        + " RETURNING message_id, created_at",
                    new String[] {"message_id", "created_at"});
            ps.setObject(1, messageId);
            ps.setObject(2, conversationId);
            ps.setLong(3, seq);
            ps.setObject(4, senderUserId);
            ps.setObject(5, senderDeviceId);
            ps.setString(6, clientMessageId);
            ps.setString(7, "CIPHERTEXT");
            ps.setString(8, envelopesJson);
            ps.setObject(9, mediaId);
            ps.setString(10, requestHash);
            ps.setString(11, snapshot.getRetentionType());
            setNullableInt(ps, 12, snapshot.getRetentionTtlDays());
            setNullableInt(ps, 13, snapshot.getRetentionMaxMessages());
            if (snapshot.getPolicyFrom() == null) {
              ps.setNull(14, java.sql.Types.TIMESTAMP);
            } else {
              ps.setTimestamp(14, java.sql.Timestamp.from(snapshot.getPolicyFrom()));
            }
            return ps;
          },
          keyHolder);
      Map<String, Object> keys = keyHolder.getKeys();
      createdAt = ((java.sql.Timestamp) keys.get("created_at")).toInstant();
    } catch (DataIntegrityViolationException e) {
      // Only a unique violation on (sender_device_id, client_message_id) is idempotent.
      // Any other constraint violation (e.g. a check constraint) is an internal error,
      // not an idempotency conflict.
      if (isUniqueViolation(e)) {
        return idempotency.replayOrConflict(senderDeviceId, clientMessageId, requestHash);
      }
      throw new RequestRejectedException(500, "internal-error", "Internal error", null);
    }

    insertOutbox(
        messageId,
        conversationId,
        seq,
        senderUserId,
        senderDeviceId,
        clientMessageId,
        request.getContentType().name(),
        createdAt,
        request.getEnvelopes(),
        correlationId,
        mediaId);

    return new SendResult(
        messageId, conversationId, seq, clientMessageId, "CIPHERTEXT", createdAt, true);
  }

  private ConversationRetentionPolicy snapshotFor(UUID conversationId) {
    ConversationRetentionPolicy snapshot = new ConversationRetentionPolicy();
    snapshot.setConversationId(conversationId);
    snapshot.setRetentionType("DEFAULT");
    var projected = retentionPolicies.findById(conversationId).orElse(null);
    if (projected == null || projected.getRetentionType() == null
        || projected.getRetentionType().isBlank()) {
      return snapshot;
    }
    String type = projected.getRetentionType().trim().toUpperCase(Locale.ROOT);
    snapshot.setRetentionType(type);
    snapshot.setPolicyFrom(projected.getPolicyFrom());
    if ("TIME_BASED".equals(type)) {
      snapshot.setRetentionTtlDays(projected.getRetentionTtlDays());
    } else if ("MESSAGE_COUNT".equals(type)) {
      snapshot.setRetentionMaxMessages(projected.getRetentionMaxMessages());
    }
    return snapshot;
  }

  private static void setNullableInt(
      java.sql.PreparedStatement statement, int index, Integer value)
      throws java.sql.SQLException {
    if (value == null) {
      statement.setNull(index, java.sql.Types.INTEGER);
    } else {
      statement.setInt(index, value);
    }
  }

  private void insertOutbox(
      UUID messageId,
      UUID conversationId,
      Long seq,
      UUID senderUserId,
      UUID senderDeviceId,
      String clientMessageId,
      String contentType,
      Instant createdAt,
      List<io.phoenixseal.contracts.message.Envelope> envelopes,
      String correlationId,
      UUID mediaId) {
    try {
      MessageCreatedV1 payload = new MessageCreatedV1();
      payload.setMessageId(messageId.toString());
      payload.setSeq(seq);
      payload.setSenderUserId(senderUserId.toString());
      payload.setSenderDeviceId(senderDeviceId.toString());
      payload.setClientMessageId(clientMessageId);
      payload.setContentType(contentType);
      payload.setCreatedAt(format(createdAt));
      payload.setRecipientDeviceIds(
          envelopes.stream()
              .map(e -> e.getRecipientDeviceId().toString())
              .distinct()
              .sorted()
              .collect(Collectors.toList()));
      if (mediaId != null) {
        payload.setMediaId(mediaId.toString());
      }

      EventEnvelope<MessageCreatedV1> envelope = EventEnvelope.of(payload);
      envelope.setEventId(messageId.toString());
      envelope.setType("message.created");
      envelope.setVersion(1);
      envelope.setOccurredAt(format(createdAt));
      envelope.setProducer("message-service");
      envelope.setCorrelationId(correlationId);
      envelope.setConversationId(conversationId.toString());

      String headers;
      try {
        headers = objectMapper.writeValueAsString(Map.of("correlationId", correlationId));
      } catch (JsonProcessingException e) {
        headers = "{}";
      }

      jdbc.update(
          "INSERT INTO outbox (event_id, event_type, version, aggregate_id, "
              + "partition_key, payload, headers, created_at, next_attempt_at) "
              + "VALUES (?, 'message.created', 1, ?, ?, ?::jsonb, ?::jsonb, now(), now())",
          messageId,
          conversationId,
          conversationId,
          objectMapper.writeValueAsString(envelope),
          headers);
    } catch (JsonProcessingException e) {
      throw new RequestRejectedException(500, "internal-error", "Internal error", null);
    }
  }

  private String canonicalHash(SendMessageRequest request, UUID mediaId) throws Exception {
    ObjectMapper canon = new ObjectMapper();
    canon.configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
    List<Object> envelopeNodes =
        request.getEnvelopes().stream()
            .sorted(Comparator.comparing(e -> e.getRecipientDeviceId().toString()))
            .map(e -> {
              LinkedHashMap<String, Object> node = new LinkedHashMap<>();
              node.put("recipientDeviceId", e.getRecipientDeviceId());
              node.put("ciphertext", e.getCiphertext());
              node.put("keyMetadata", canonicalNode(e.getKeyMetadata()));
              return node;
            })
            .collect(Collectors.toList());
    LinkedHashMap<String, Object> root = new LinkedHashMap<>();
    root.put("conversationId", request.getConversationId());
    root.put("contentType", request.getContentType().name());
    root.put("envelopes", envelopeNodes);
    if (mediaId != null) {
      root.put("mediaId", mediaId.toString());
    }
    String json = canon.writeValueAsString(root);
    return hex(MessageDigest.getInstance("SHA-256").digest(json.getBytes(StandardCharsets.UTF_8)));
  }

  @SuppressWarnings("unchecked")
  private Object canonicalNode(Object node) {
    if (node instanceof Map<?, ?> map) {
      List<String> names = map.keySet().stream().map(String::valueOf).sorted().toList();
      LinkedHashMap<String, Object> m = new LinkedHashMap<>();
      for (String name : names) {
        m.put(name, canonicalNode(map.get(name)));
      }
      return m;
    }
    if (node instanceof List<?> list) {
      List<Object> out = new ArrayList<>();
      for (Object element : list) {
        out.add(canonicalNode(element));
      }
      return out;
    }
    return node;
  }

  private static String hex(byte[] bytes) {
    StringBuilder out = new StringBuilder(bytes.length * 2);
    for (byte b : bytes) {
      out.append("0123456789abcdef".charAt(b >> 4 & 0xF));
      out.append("0123456789abcdef".charAt(b & 0xF));
    }
    return out.toString();
  }

  /**
   * True only when the violation chain carries a PostgreSQL unique_violation (SQL state 23505) on
   * the idempotency index. Other constraint violations are internal errors, not idempotency
   * conflicts.
   */
  private static boolean isUniqueViolation(DataIntegrityViolationException e) {
    Throwable cause = e.getCause();
    while (cause != null) {
      if (cause instanceof PSQLException psql && "23505".equals(psql.getSQLState())) {
        return true;
      }
      cause = cause.getCause();
    }
    return false;
  }

  private static byte[] decodeLenient(String base64) {
    try {
      return Base64.getDecoder().decode(base64);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  private List<ProblemField> validate(SendMessageRequest request) {
    List<ProblemField> errors = new ArrayList<>();

    if (request.getConversationId() == null) {
      errors.add(field("/conversationId", "required", "required"));
    }

    if (request.getContentType() == null) {
      errors.add(field("/contentType", "required", "required"));
    }

    final String clientMessageId = request.getClientMessageId();
    if (clientMessageId == null || !clientMessageId.matches("^[A-Za-z0-9._:-]{1,128}$")) {
      errors.add(
          field(
              "/clientMessageId", "invalid-format", "must be 1-128 characters from A-Za-z0-9._:-"));
    }

    String mediaId = request.getMediaId();
    if (mediaId != null) {
      try {
        UUID.fromString(mediaId);
      } catch (IllegalArgumentException e) {
        errors.add(field("/mediaId", "invalid-format", "must be a valid UUID"));
      }
    }

    List<Envelope> envelopes = request.getEnvelopes();
    if (envelopes == null || envelopes.isEmpty() || envelopes.size() > 100) {
      errors.add(field("/envelopes", "invalid-format", "must contain 1-100 envelopes"));
    } else {
      Set<String> seen = new java.util.HashSet<>();
      for (int i = 0; i < envelopes.size(); i++) {
        Envelope envelope = envelopes.get(i);
        String prefix = "/envelopes/" + i;

        if (envelope.getRecipientDeviceId() == null) {
          errors.add(field(prefix + "/recipientDeviceId", "required", "required"));
        } else if (!seen.add(envelope.getRecipientDeviceId().toString())) {
          errors.add(
              field(
                  prefix + "/recipientDeviceId", "invalid-format", "duplicate recipientDeviceId"));
        }

        if (envelope.getCiphertext() == null) {
          errors.add(field(prefix + "/ciphertext", "required", "required"));
        } else {
          byte[] decoded = decodeLenient(envelope.getCiphertext());
          if (decoded == null) {
            errors.add(field(prefix + "/ciphertext", "invalid-format", "malformed base64"));
          } else if (decoded.length < 1 || decoded.length > MAX_CIPHERTEXT_BYTES) {
            errors.add(
                field(
                    prefix + "/ciphertext",
                    "too-large",
                    "decoded length must be between 1 and 16384 bytes"));
          }
        }

        if (envelope.getKeyMetadata() == null) {
          errors.add(field(prefix + "/keyMetadata", "required", "required"));
        } else if (!(envelope.getKeyMetadata() instanceof Map)) {
          errors.add(field(prefix + "/keyMetadata", "invalid-format", "must be an object"));
        } else {
          @SuppressWarnings("unchecked")
          Map<String, Object> keyMetadata = (Map<String, Object>) envelope.getKeyMetadata();
          Object scheme = keyMetadata.get("scheme");
          if (scheme == null || !"signal-v1".equals(String.valueOf(scheme))) {
            errors.add(
                field(prefix + "/keyMetadata/scheme", "invalid-format", "must be signal-v1"));
          }
          try {
            if (objectMapper.writeValueAsBytes(envelope.getKeyMetadata()).length
                > MAX_KEY_METADATA_BYTES) {
              errors.add(field(prefix + "/keyMetadata", "too-large", "must be at most 1024 bytes"));
            }
          } catch (JsonProcessingException e) {
            errors.add(field(prefix + "/keyMetadata", "invalid-format", "unserializable"));
          }
        }
      }
    }

    return errors;
  }

  private static UUID parseMediaId(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    return UUID.fromString(value);
  }

  private static ProblemField field(String pointer, String code, String detail) {
    ProblemField f = new ProblemField();
    f.setPointer(pointer);
    f.setCode(code);
    f.setDetail(detail);
    return f;
  }

  /** Formats an instant as the wire {@code createdAt} value. */
  public static String format(java.time.Instant instant) {
    String text = instant.toString();
    if (!text.contains(".")) {
      text = text.replace("Z", ".000Z");
    }
    return text;
  }
}
