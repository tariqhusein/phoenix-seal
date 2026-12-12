package io.phoenixseal.conversation.web;

import io.phoenixseal.common.security.UserContext;
import io.phoenixseal.conversation.entity.Conversation;
import io.phoenixseal.conversation.entity.Membership;
import io.phoenixseal.conversation.entity.RecordRequest;
import io.phoenixseal.conversation.exception.ConversationException;
import io.phoenixseal.conversation.model.RetentionPolicy;
import io.phoenixseal.conversation.service.ConversationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.isNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Integration tests for ConversationController.
 */
@ExtendWith(MockitoExtension.class)
class ConversationControllerTest {

  @Mock
  private ConversationService conversationService;

  private MockMvc mockMvc;
  private UUID userId;
  private UUID conversationId;
  private UUID participantId;

  @BeforeEach
  void setUp() {
    ConversationController controller = new ConversationController(conversationService);
    mockMvc = MockMvcBuilders.standaloneSetup(controller)
        .setControllerAdvice(new io.phoenixseal.conversation.exception.GlobalExceptionHandler())
        .addInterceptors(new io.phoenixseal.common.web.UserContextHandlerInterceptor())
        .alwaysDo(result -> {
            // Debug: print response status and error
            if (result.getResponse().getStatus() >= 400) {
                System.err.println("Request failed: " + result.getRequest().getRequestURI() + " - Status: " + result.getResponse().getStatus());
                if (result.getResolvedException() != null) {
                    result.getResolvedException().printStackTrace();
                }
            }
        })
        .build();

    userId = UUID.randomUUID();
    conversationId = UUID.randomUUID();
    participantId = UUID.randomUUID();

    // Set up UserContext for tests (for same-thread access)
    UserContext.set(userId.toString(), "test-correlation-id");
  }

  @Test
  void createOneToOne_validRequest_returns201() throws Exception {
    // Given
    Conversation conversation = Conversation.builder()
        .id(conversationId)
        .type(Conversation.ConversationType.ONE_TO_ONE)
        .participantLimit(20)
        .createdBy(userId)
        .retentionPolicy(RetentionPolicy.defaultPolicy())
        .recordStatus(Conversation.RecordStatus.NONE)
        .createdAt(OffsetDateTime.now())
        .updatedAt(OffsetDateTime.now())
        .build();

    Membership membership1 = Membership.builder()
        .userId(userId)
        .role(Membership.Role.MEMBER)
        .joinedAt(OffsetDateTime.now())
        .build();

    Membership membership2 = Membership.builder()
        .userId(participantId)
        .role(Membership.Role.MEMBER)
        .joinedAt(OffsetDateTime.now())
        .build();

    conversation.setMemberships(List.of(membership1, membership2));

    when(conversationService.createOneToOne(userId, participantId))
        .thenReturn(conversation);

    // When/Then
    mockMvc.perform(post("/api/v1/conversations")
            .header("X-User-Id", userId.toString())
            .header("X-Correlation-Id", "test-correlation-id")
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {
                  "type": "ONE_TO_ONE",
                  "participants": ["%s"]
                }
                """.formatted(participantId)))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.conversationId").value(conversationId.toString()))
        .andExpect(jsonPath("$.type").value("ONE_TO_ONE"));
  }

  @Test
  void createGroup_validRequest_returns201() throws Exception {
    // Given
    Conversation conversation = Conversation.builder()
        .id(conversationId)
        .type(Conversation.ConversationType.GROUP)
        .name("Test Group")
        .participantLimit(20)
        .createdBy(userId)
        .retentionPolicy(RetentionPolicy.defaultPolicy())
        .recordStatus(Conversation.RecordStatus.NONE)
        .createdAt(OffsetDateTime.now())
        .updatedAt(OffsetDateTime.now())
        .build();

    when(conversationService.createGroup(eq(userId), anyList(), eq("Test Group"), eq("Description")))
        .thenReturn(conversation);

    // When/Then
    mockMvc.perform(post("/api/v1/conversations")
            .header("X-User-Id", userId.toString())
            .header("X-Correlation-Id", "test-correlation-id")
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {
                  "type": "GROUP",
                  "participants": ["%s", "%s"],
                  "name": "Test Group",
                  "description": "Description"
                }
                """.formatted(participantId, UUID.randomUUID())))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.conversationId").value(conversationId.toString()))
        .andExpect(jsonPath("$.type").value("GROUP"))
        .andExpect(jsonPath("$.name").value("Test Group"));
  }

  @Test
  void createOneToOne_sameUser_returns400() throws Exception {
    when(conversationService.createOneToOne(any(), any()))
        .thenThrow(new ConversationException("CANNOT_CREATE_WITH_SELF", "Cannot create a conversation with yourself", HttpStatus.BAD_REQUEST));

    mockMvc.perform(post("/api/v1/conversations")
            .header("X-User-Id", userId.toString())
            .header("X-Correlation-Id", "test-correlation-id")
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {
                  "type": "ONE_TO_ONE",
                  "participants": ["%s"]
                }
                """.formatted(userId)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("CANNOT_CREATE_WITH_SELF"));
  }

  @Test
  void createOneToOne_wrongParticipantCount_returns400() throws Exception {
    UUID otherId = UUID.randomUUID();
    mockMvc.perform(post("/api/v1/conversations")
            .header("X-User-Id", userId.toString())
            .header("X-Correlation-Id", "test-correlation-id")
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {
                  "type": "ONE_TO_ONE",
                  "participants": ["%s", "%s"]
                }
                """.formatted(otherId, UUID.randomUUID())))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_PARTICIPANT_COUNT"));
  }

  @Test
  void getConversation_valid_returns200() throws Exception {
    // Given
    Conversation conversation = Conversation.builder()
        .id(conversationId)
        .type(Conversation.ConversationType.ONE_TO_ONE)
        .participantLimit(20)
        .createdBy(userId)
        .retentionPolicy(RetentionPolicy.defaultPolicy())
        .recordStatus(Conversation.RecordStatus.NONE)
        .createdAt(OffsetDateTime.now())
        .updatedAt(OffsetDateTime.now())
        .build();

    Membership membership = Membership.builder()
        .userId(userId)
        .role(Membership.Role.MEMBER)
        .joinedAt(OffsetDateTime.now())
        .build();

    conversation.setMemberships(List.of(membership));

    when(conversationService.getConversationForParticipant(conversationId, userId))
        .thenReturn(conversation);

    // When/Then
    mockMvc.perform(get("/api/v1/conversations/{conversationId}", conversationId)
            .header("X-User-Id", userId.toString())
            .header("X-Correlation-Id", "test-correlation-id"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.conversationId").value(conversationId.toString()))
        .andExpect(jsonPath("$.type").value("ONE_TO_ONE"));
  }

  @Test
  void getConversation_notParticipant_returns404() throws Exception {
    when(conversationService.getConversationForParticipant(conversationId, userId))
        .thenThrow(new io.phoenixseal.conversation.exception.ConversationException(
            "NOT_PARTICIPANT", "User is not a participant", org.springframework.http.HttpStatus.NOT_FOUND));

    mockMvc.perform(get("/api/v1/conversations/{conversationId}", conversationId)
            .header("X-User-Id", userId.toString())
            .header("X-Correlation-Id", "test-correlation-id"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_PARTICIPANT"));
  }

  @Test
  void listConversations_returns200() throws Exception {
    // Given
    var pageResponse = ConversationDtos.ConversationPageResponse.builder()
        .conversations(List.of())
        .hasMore(false)
        .nextCursor(null)
        .build();

    when(conversationService.listConversations(any(UUID.class), isNull(), isNull(), isNull()))
        .thenReturn(pageResponse);

    // When/Then
    mockMvc.perform(get("/api/v1/conversations")
            .header("X-User-Id", userId.toString())
            .header("X-Correlation-Id", "test-correlation-id"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.conversations").isArray())
        .andExpect(jsonPath("$.hasMore").value(false));
  }

  @Test
  void updateConversation_valid_returns200() throws Exception {
    // Given
    Conversation conversation = Conversation.builder()
        .id(conversationId)
        .type(Conversation.ConversationType.GROUP)
        .name("Updated Name")
        .participantLimit(20)
        .createdBy(userId)
        .retentionPolicy(RetentionPolicy.defaultPolicy())
        .recordStatus(Conversation.RecordStatus.NONE)
        .createdAt(OffsetDateTime.now())
        .updatedAt(OffsetDateTime.now())
        .build();

    Membership membership = Membership.builder()
        .userId(userId)
        .role(Membership.Role.ADMIN)
        .joinedAt(OffsetDateTime.now())
        .build();

    conversation.setMemberships(List.of(membership));

    when(conversationService.updateConversation(eq(conversationId), eq(userId), any()))
        .thenReturn(conversation);

    // When/Then
    mockMvc.perform(patch("/api/v1/conversations/{conversationId}", conversationId)
            .header("X-User-Id", userId.toString())
            .header("X-Correlation-Id", "test-correlation-id")
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {
                  "name": "Updated Name"
                }
                """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Updated Name"));
  }

  @Test
  void addParticipant_valid_returns200() throws Exception {
    // Given
    Conversation conversation = Conversation.builder()
        .id(conversationId)
        .type(Conversation.ConversationType.GROUP)
        .participantLimit(20)
        .createdBy(userId)
        .retentionPolicy(RetentionPolicy.defaultPolicy())
        .recordStatus(Conversation.RecordStatus.NONE)
        .createdAt(OffsetDateTime.now())
        .updatedAt(OffsetDateTime.now())
        .build();

    Membership membership = Membership.builder()
        .userId(userId)
        .role(Membership.Role.ADMIN)
        .joinedAt(OffsetDateTime.now())
        .build();

    conversation.setMemberships(List.of(membership));

    when(conversationService.getConversationForParticipant(conversationId, userId))
        .thenReturn(conversation);
    when(conversationService.addParticipant(conversationId, userId, participantId))
        .thenReturn(Membership.builder()
                .userId(participantId)
                .role(Membership.Role.MEMBER)
                .joinedAt(OffsetDateTime.now())
                .build());

    // When/Then
    mockMvc.perform(post("/api/v1/conversations/{conversationId}/participants", conversationId)
            .header("X-User-Id", userId.toString())
            .header("X-Correlation-Id", "test-correlation-id")
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {
                  "userId": "%s"
                }
                """.formatted(participantId)))
        .andExpect(status().isOk());
  }

  @Test
  void removeParticipant_valid_returns204() throws Exception {
    doNothing().when(conversationService).removeParticipant(conversationId, userId, participantId);

    mockMvc.perform(delete("/api/v1/conversations/{conversationId}/participants/{userId}",
            conversationId, participantId)
            .header("X-User-Id", userId.toString())
            .header("X-Correlation-Id", "test-correlation-id"))
        .andExpect(status().isNoContent());
  }

  @Test
  void leaveConversation_valid_returns204() throws Exception {
    doNothing().when(conversationService).leaveConversation(conversationId, userId);

    mockMvc.perform(delete("/api/v1/conversations/{conversationId}/participants/me", conversationId)
            .header("X-User-Id", userId.toString())
            .header("X-Correlation-Id", "test-correlation-id"))
        .andExpect(status().isNoContent());
  }

  @Test
  void requestRecord_valid_returns201() throws Exception {
    // Given
    UUID requestId = UUID.randomUUID();
    RecordRequest request = RecordRequest.builder()
        .id(requestId)
        .conversation(Conversation.builder().id(conversationId).build())
        .requesterId(userId)
        .status(RecordRequest.Status.REQUESTED)
        .createdAt(OffsetDateTime.now())
        .build();

    when(conversationService.requestRecord(any(UUID.class), any(UUID.class)))
        .thenReturn(request);

    // When/Then
    mockMvc.perform(post("/api/v1/conversations/{conversationId}/record-request", conversationId)
            .header("X-User-Id", userId.toString())
            .header("X-Correlation-Id", "test-correlation-id"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.requestId").value(requestId.toString()))
        .andExpect(jsonPath("$.status").value("REQUESTED"));
  }

  @Test
  void approveRecord_valid_returns204() throws Exception {
    UUID requestId = UUID.randomUUID();
    doNothing().when(conversationService).approveRecord(conversationId, requestId, userId);

    mockMvc.perform(post("/api/v1/conversations/{conversationId}/record-request/{requestId}/approve",
            conversationId, requestId)
            .header("X-User-Id", userId.toString())
            .header("X-Correlation-Id", "test-correlation-id"))
        .andExpect(status().isNoContent());
  }

  @Test
  void declineRecord_valid_returns204() throws Exception {
    UUID requestId = UUID.randomUUID();
    doNothing().when(conversationService).declineRecord(conversationId, requestId, userId);

    mockMvc.perform(post("/api/v1/conversations/{conversationId}/record-request/{requestId}/decline",
            conversationId, requestId)
            .header("X-User-Id", userId.toString())
            .header("X-Correlation-Id", "test-correlation-id"))
        .andExpect(status().isNoContent());
  }

  @Test
  void revokeRecord_valid_returns204() throws Exception {
    doNothing().when(conversationService).revokeRecord(conversationId, userId);

    mockMvc.perform(delete("/api/v1/conversations/{conversationId}/record", conversationId)
            .header("X-User-Id", userId.toString())
            .header("X-Correlation-Id", "test-correlation-id"))
        .andExpect(status().isNoContent());
  }
}