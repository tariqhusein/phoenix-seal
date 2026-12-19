package io.phoenixseal.conversation.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.phoenixseal.conversation.service.ConversationService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class InternalConversationControllerTest {

  private static final UUID CONVERSATION_ID =
      UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

  @Test
  void returnsParticipantsOnSuccess() {
    ConversationService service = mock(ConversationService.class);
    when(service.getParticipantIds(CONVERSATION_ID)).thenReturn(List.of("a", "b"));

    var response =
        new InternalConversationController(service).getParticipantIds(CONVERSATION_ID, "gateway");

    assertEquals(HttpStatus.OK, response.getStatusCode());
    assertEquals(List.of("a", "b"), response.getBody());
    verify(service).getParticipantIds(CONVERSATION_ID);
  }

  @Test
  void rejectsMissingRequesterBeforeServiceCall() {
    ConversationService service = mock(ConversationService.class);

    var response =
        new InternalConversationController(service).getParticipantIds(CONVERSATION_ID, " ");

    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    verify(service, org.mockito.Mockito.never()).getParticipantIds(CONVERSATION_ID);
  }

  @Test
  void returnsNotFoundWhenConversationDoesNotExist() {
    ConversationService service = mock(ConversationService.class);
    when(service.getParticipantIds(CONVERSATION_ID)).thenReturn(null);

    var response =
        new InternalConversationController(service).getParticipantIds(CONVERSATION_ID, "gateway");

    assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
  }
}
