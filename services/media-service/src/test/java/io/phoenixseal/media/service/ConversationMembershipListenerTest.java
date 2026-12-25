package io.phoenixseal.media.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.media.domain.ConversationMemberRef;
import io.phoenixseal.media.domain.ConversationMemberRefId;
import io.phoenixseal.media.repository.ConversationMemberRefRepository;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.support.Acknowledgment;

class ConversationMembershipListenerTest {

  private static final UUID CONVERSATION_ID =
      UUID.fromString("00000000-0000-4000-8000-000000000001");
  private static final UUID USER_A =
      UUID.fromString("00000000-0000-4000-8000-000000000011");
  private static final UUID USER_B =
      UUID.fromString("00000000-0000-4000-8000-000000000012");

  private ConversationMemberRefRepository members;
  private Acknowledgment ack;
  private ConversationMembershipListener listener;

  @BeforeEach
  void setUp() {
    members = mock(ConversationMemberRefRepository.class);
    ack = mock(Acknowledgment.class);
    listener = new ConversationMembershipListener(new ObjectMapper(), members);
  }

  private static ConversationMemberRefId memberId(UUID conversationId, UUID userId) {
    ConversationMemberRefId id = new ConversationMemberRefId();
    id.setConversationId(conversationId);
    id.setUserId(userId);
    return id;
  }

  @Test
  void conversationCreatedProjectsAllParticipants() throws Exception {
    String event =
        "{\"payload\":{\"conversationId\":\""
            + CONVERSATION_ID
            + "\",\"participants\":[{\"userId\":\""
            + USER_A
            + "\"},{\"userId\":\""
            + USER_B
            + "\"}]}}";

    listener.onConversationCreated(event, ack);

    ArgumentCaptor<ConversationMemberRef> captor =
        ArgumentCaptor.forClass(ConversationMemberRef.class);
    verify(members, times(2)).save(captor.capture());
    assertThat(captor.getAllValues())
        .extracting(ConversationMemberRef::getConversationId)
        .containsOnly(CONVERSATION_ID);
    assertThat(captor.getAllValues())
        .extracting(ConversationMemberRef::getUserId)
        .containsExactly(USER_A, USER_B);
    verify(ack).acknowledge();
  }

  @Test
  void conversationCreatedIgnoresEmptyParticipantList() throws Exception {
    String event =
        "{\"payload\":{\"conversationId\":\"" + CONVERSATION_ID + "\",\"participants\":[]}}";

    listener.onConversationCreated(event, ack);

    verify(members, never()).save(any());
    verify(ack).acknowledge();
  }

  @Test
  void participantAddedInsertsNewMember() throws Exception {
    when(members.existsById(memberId(CONVERSATION_ID, USER_A))).thenReturn(false);
    String event =
        "{\"payload\":{\"conversationId\":\""
            + CONVERSATION_ID
            + "\",\"userId\":\""
            + USER_A
            + "\"}}";

    listener.onParticipantAdded(event, ack);

    ArgumentCaptor<ConversationMemberRef> captor =
        ArgumentCaptor.forClass(ConversationMemberRef.class);
    verify(members).save(captor.capture());
    assertThat(captor.getValue().getConversationId()).isEqualTo(CONVERSATION_ID);
    assertThat(captor.getValue().getUserId()).isEqualTo(USER_A);
    verify(ack).acknowledge();
  }

  @Test
  void participantAddedIsIdempotentForExistingMember() throws Exception {
    when(members.existsById(memberId(CONVERSATION_ID, USER_A))).thenReturn(true);
    String event =
        "{\"payload\":{\"conversationId\":\""
            + CONVERSATION_ID
            + "\",\"userId\":\""
            + USER_A
            + "\"}}";

    listener.onParticipantAdded(event, ack);

    verify(members, never()).save(any());
    verify(ack).acknowledge();
  }

  @Test
  void participantRemovedDeletesExistingMember() throws Exception {
    when(members.existsById(memberId(CONVERSATION_ID, USER_A))).thenReturn(true);
    String event =
        "{\"payload\":{\"conversationId\":\""
            + CONVERSATION_ID
            + "\",\"userId\":\""
            + USER_A
            + "\"}}";

    listener.onParticipantRemoved(event, ack);

    ArgumentCaptor<ConversationMemberRefId> captor =
        ArgumentCaptor.forClass(ConversationMemberRefId.class);
    verify(members).deleteById(captor.capture());
    assertThat(captor.getValue().getConversationId()).isEqualTo(CONVERSATION_ID);
    assertThat(captor.getValue().getUserId()).isEqualTo(USER_A);
    verify(ack).acknowledge();
  }

  @Test
  void participantLeftIsIdempotentForUnknownMember() throws Exception {
    when(members.existsById(memberId(CONVERSATION_ID, USER_B))).thenReturn(false);
    String event =
        "{\"payload\":{\"conversationId\":\""
            + CONVERSATION_ID
            + "\",\"userId\":\""
            + USER_B
            + "\"}}";

    listener.onParticipantRemoved(event, ack);

    verify(members, never()).deleteById(any(ConversationMemberRefId.class));
    verify(ack).acknowledge();
  }
}
