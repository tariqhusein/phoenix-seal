package io.phoenixseal.message.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.message.domain.ConversationMemberRef;
import io.phoenixseal.message.domain.ConversationMemberRefId;
import io.phoenixseal.message.domain.ConversationRef;
import io.phoenixseal.message.domain.ConversationSequences;
import io.phoenixseal.message.repository.ConversationMemberRefRepository;
import io.phoenixseal.message.repository.ConversationRefRepository;
import io.phoenixseal.message.repository.ConversationSequencesRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Maintains the local conversation and membership projection from conversation events. */
@Component
@RequiredArgsConstructor
public class ConversationMembershipListener {

  private final ObjectMapper objectMapper;
  private final ConversationRefRepository conversations;
  private final ConversationMemberRefRepository members;
  private final ConversationSequencesRepository sequences;

  /** Applies a conversation creation event and its initial participant set. */
  @KafkaListener(topics = "conversation.created.v1", groupId = "message-service-membership")
  @Transactional(rollbackFor = Exception.class)
  public void onConversationCreated(String rawEvent) throws Exception {
    JsonNode payload = payload(rawEvent);
    UUID conversationId = UUID.fromString(payload.get("conversationId").asText());
    if (!conversations.existsById(conversationId)) {
      ConversationRef ref = new ConversationRef();
      ref.setConversationId(conversationId);
      conversations.save(ref);
      seedSequenceRow(conversationId);
    }
    JsonNode participants = payload.path("participants");
    if (participants.isArray()) {
      for (JsonNode participant : participants) {
        upsertMember(conversationId, UUID.fromString(participant.get("userId").asText()));
      }
    }
  }

  /** Applies a participant-added event. */
  @KafkaListener(
      topics = "conversation.participant.added.v1", groupId = "message-service-membership")
  @Transactional(rollbackFor = Exception.class)
  public void onParticipantAdded(String rawEvent) throws Exception {
    JsonNode payload = payload(rawEvent);
    UUID conversationId = UUID.fromString(payload.get("conversationId").asText());
    ensureConversation(conversationId);
    upsertMember(conversationId, UUID.fromString(payload.get("userId").asText()));
  }

  /** Applies participant removal and leave events. */
  @KafkaListener(
      topics = {"conversation.participant.removed.v1", "conversation.participant.left.v1"},
      groupId = "message-service-membership")
  @Transactional(rollbackFor = Exception.class)
  public void onParticipantRemoved(String rawEvent) throws Exception {
    JsonNode payload = payload(rawEvent);
    ConversationMemberRefId memberId = new ConversationMemberRefId();
    memberId.setConversationId(UUID.fromString(payload.get("conversationId").asText()));
    memberId.setUserId(UUID.fromString(payload.get("userId").asText()));
    members.deleteById(memberId);
  }

  private JsonNode payload(String rawEvent) throws Exception {
    return objectMapper.readTree(rawEvent).path("payload");
  }

  private void ensureConversation(UUID conversationId) {
    if (!conversations.existsById(conversationId)) {
      ConversationRef ref = new ConversationRef();
      ref.setConversationId(conversationId);
      conversations.save(ref);
      seedSequenceRow(conversationId);
    }
  }

  /** Creates the seq counter row (0) so the first send allocates seq 1. */
  private void seedSequenceRow(UUID conversationId) {
    ConversationSequences counter = new ConversationSequences();
    counter.setConversationId(conversationId);
    counter.setLastSeq(0L);
    sequences.save(counter);
  }

  private void upsertMember(UUID conversationId, UUID userId) {
    ConversationMemberRef member = new ConversationMemberRef();
    member.setConversationId(conversationId);
    member.setUserId(userId);
    members.save(member);
  }
}
