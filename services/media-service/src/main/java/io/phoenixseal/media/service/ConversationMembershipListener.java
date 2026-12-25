package io.phoenixseal.media.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.media.domain.ConversationMemberRef;
import io.phoenixseal.media.domain.ConversationMemberRefId;
import io.phoenixseal.media.repository.ConversationMemberRefRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Maintains the local conversation membership projection from conversation events. */
@Component
@RequiredArgsConstructor
public class ConversationMembershipListener {

  private final ObjectMapper objectMapper;
  private final ConversationMemberRefRepository members;

  /**
   * Applies a conversation creation event and its initial participant set.
   *
   * @param rawEvent the raw event envelope JSON
   * @param ack the manual acknowledgment handle
   * @throws Exception when the event cannot be parsed
   */
  @KafkaListener(
      topics = "conversation.created.v1",
      groupId = "media-service-membership",
      containerFactory = "kafkaListenerContainerFactory")
  @Transactional(rollbackFor = Exception.class)
  public void onConversationCreated(String rawEvent, Acknowledgment ack) throws Exception {
    JsonNode payload = payload(rawEvent);
    UUID conversationId = UUID.fromString(payload.get("conversationId").asText());
    JsonNode participants = payload.path("participants");
    if (participants.isArray()) {
      for (JsonNode participant : participants) {
        upsertMember(conversationId, UUID.fromString(participant.get("userId").asText()));
      }
    }
    acknowledgeAfterCommit(ack);
  }

  /**
   * Applies a participant-added event.
   *
   * @param rawEvent the raw event envelope JSON
   * @param ack the manual acknowledgment handle
   * @throws Exception when the event cannot be parsed
   */
  @KafkaListener(
      topics = "conversation.participant.added.v1",
      groupId = "media-service-membership",
      containerFactory = "kafkaListenerContainerFactory")
  @Transactional(rollbackFor = Exception.class)
  public void onParticipantAdded(String rawEvent, Acknowledgment ack) throws Exception {
    JsonNode payload = payload(rawEvent);
    UUID conversationId = UUID.fromString(payload.get("conversationId").asText());
    upsertMember(conversationId, UUID.fromString(payload.get("userId").asText()));
    acknowledgeAfterCommit(ack);
  }

  /**
   * Applies participant removal and leave events idempotently.
   *
   * @param rawEvent the raw event envelope JSON
   * @param ack the manual acknowledgment handle
   * @throws Exception when the event cannot be parsed
   */
  @KafkaListener(
      topics = {"conversation.participant.removed.v1", "conversation.participant.left.v1"},
      groupId = "media-service-membership",
      containerFactory = "kafkaListenerContainerFactory")
  @Transactional(rollbackFor = Exception.class)
  public void onParticipantRemoved(String rawEvent, Acknowledgment ack) throws Exception {
    JsonNode payload = payload(rawEvent);
    ConversationMemberRefId memberId = new ConversationMemberRefId();
    memberId.setConversationId(UUID.fromString(payload.get("conversationId").asText()));
    memberId.setUserId(UUID.fromString(payload.get("userId").asText()));
    if (members.existsById(memberId)) {
      members.deleteById(memberId);
    }
    acknowledgeAfterCommit(ack);
  }

  private JsonNode payload(String rawEvent) throws Exception {
    return objectMapper.readTree(rawEvent).path("payload");
  }

  private void acknowledgeAfterCommit(Acknowledgment ack) {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              ack.acknowledge();
            }
          });
    } else {
      ack.acknowledge();
    }
  }

  private void upsertMember(UUID conversationId, UUID userId) {
    ConversationMemberRefId memberId = new ConversationMemberRefId();
    memberId.setConversationId(conversationId);
    memberId.setUserId(userId);
    if (members.existsById(memberId)) {
      return;
    }
    ConversationMemberRef member = new ConversationMemberRef();
    member.setConversationId(conversationId);
    member.setUserId(userId);
    members.save(member);
  }
}
