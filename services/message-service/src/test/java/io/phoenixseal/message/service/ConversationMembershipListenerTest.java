package io.phoenixseal.message.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.message.domain.ConversationMemberRef;
import io.phoenixseal.message.domain.ConversationRef;
import io.phoenixseal.message.domain.ConversationSequences;
import io.phoenixseal.message.repository.ConversationMemberRefRepository;
import io.phoenixseal.message.repository.ConversationRefRepository;
import io.phoenixseal.message.repository.ConversationSequencesRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ConversationMembershipListenerTest {
  private static final UUID CONVERSATION_ID =
      UUID.fromString("11111111-1111-1111-1111-111111111111");
  private static final UUID USER_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

  @Mock private ConversationRefRepository conversations;
  @Mock private ConversationMemberRefRepository members;
  @Mock private ConversationSequencesRepository sequences;
  private ConversationMembershipListener listener;

  @BeforeEach
  void setUp() {
    listener =
        new ConversationMembershipListener(new ObjectMapper(), conversations, members, sequences);
  }

  @Test
  void conversationCreatedCreatesProjectionAndInitialMembers() throws Exception {
    when(conversations.existsById(CONVERSATION_ID)).thenReturn(false);
    String event =
        "{\"payload\":{\"conversationId\":\""
            + CONVERSATION_ID
            + "\",\"participants\":[{\"userId\":\""
            + USER_ID
            + "\"}]}}";

    listener.onConversationCreated(event);

    verify(conversations).save(any(ConversationRef.class));
    verify(members).save(any(ConversationMemberRef.class));
    verify(sequences).save(any(ConversationSequences.class));
  }

  @Test
  void conversationCreatedSkipsExistingConversationWithoutParticipants() throws Exception {
    when(conversations.existsById(CONVERSATION_ID)).thenReturn(true);

    listener.onConversationCreated(
        "{\"payload\":{\"conversationId\":\"" + CONVERSATION_ID + "\"}}");

    verify(conversations).existsById(CONVERSATION_ID);
  }

  @Test
  void participantAddedEnsuresConversationAndUpsertsMember() throws Exception {
    when(conversations.existsById(CONVERSATION_ID)).thenReturn(false);

    listener.onParticipantAdded(
        "{\"payload\":{\"conversationId\":\""
            + CONVERSATION_ID
            + "\",\"userId\":\""
            + USER_ID
            + "\"}}");

    verify(conversations).save(any(ConversationRef.class));
    verify(members).save(any(ConversationMemberRef.class));
  }

  @Test
  void participantRemovedDeletesMembershipProjection() throws Exception {
    listener.onParticipantRemoved(
        "{\"payload\":{\"conversationId\":\""
            + CONVERSATION_ID
            + "\",\"userId\":\""
            + USER_ID
            + "\"}}");

    verify(members).deleteById(any());
  }

  @Test
  void malformedEventPropagatesCheckedParsingFailure() {
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> listener.onParticipantAdded("{not-json"))
        .isInstanceOf(Exception.class);
  }
}
