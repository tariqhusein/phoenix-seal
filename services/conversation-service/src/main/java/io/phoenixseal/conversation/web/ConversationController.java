package io.phoenixseal.conversation.web;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import io.phoenixseal.common.security.UserContext;
import io.phoenixseal.conversation.entity.Conversation;
import io.phoenixseal.conversation.entity.Membership;
import io.phoenixseal.conversation.entity.RecordRequest;
import io.phoenixseal.conversation.exception.ConversationException;
import io.phoenixseal.conversation.service.ConversationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for conversation endpoints.
 * All endpoints require authentication via gateway (X-User-Id header).
 */
@RestController
@RequestMapping("/api/v1/conversations")
@Tag(name = "Conversations", description = "Conversation management endpoints")
public class ConversationController {

    /**
     * Creates a new conversation controller.
     *
     * @param conversationService the conversation service
     */

  private final ConversationService conversationService;

  public ConversationController(ConversationService conversationService) {
    this.conversationService = conversationService;
  }

  /**
   * Create a new conversation (1:1 or group).
   */
  @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(summary = "Create a conversation",
      description = "Creates a 1:1 or group conversation. For 1:1, provide exactly one participant. For group, provide at least one participant; the creator is added automatically.")
  @ApiResponses(value = {
      @ApiResponse(responseCode = "201", description = "Conversation created",
          content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
              schema = @Schema(implementation = ConversationDtos.ConversationResponse.class))),
      @ApiResponse(responseCode = "400", description = "Invalid request (validation error, participant limit, etc.)",
          content = @Content(mediaType = "application/problem+json")),
      @ApiResponse(responseCode = "403", description = "Contact pending approval or blocked by recipient",
          content = @Content(mediaType = "application/problem+json")),
      @ApiResponse(responseCode = "401", description = "Unauthorized",
          content = @Content(mediaType = "application/problem+json"))
  })
  public ResponseEntity<ConversationDtos.ConversationResponse> createConversation(
      @Valid @RequestBody ConversationDtos.CreateConversationRequest request) {

    String userIdStr = UserContext.getUserId();
    if (userIdStr == null) {
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
    }
    UUID userId = UUID.fromString(userIdStr);

    Conversation conversation;
    if (request.getType() == ConversationDtos.Type.ONE_TO_ONE) {
      if (request.getParticipants().size() != 1) {
        throw ConversationException.invalidParticipantCountOneToOne();
      }
      conversation = conversationService.createOneToOne(userId, request.getParticipants().get(0));
    } else {
      conversation = conversationService.createGroup(
          userId, request.getParticipants(), request.getName(), request.getDescription());
    }

    ConversationDtos.ConversationResponse response = toConversationResponse(conversation, userId);
    return ResponseEntity.status(HttpStatus.CREATED).body(response);
  }

  /**
   * Get conversation details.
   */
  @GetMapping(value = "/{conversationId}", produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(summary = "Get conversation details",
      description = "Returns full conversation details including participants, retention policy, and record status.")
  @ApiResponses(value = {
      @ApiResponse(responseCode = "200", description = "Conversation details",
          content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
              schema = @Schema(implementation = ConversationDtos.ConversationResponse.class))),
      @ApiResponse(responseCode = "404", description = "Conversation not found or user not a participant",
          content = @Content(mediaType = "application/problem+json")),
      @ApiResponse(responseCode = "401", description = "Unauthorized",
          content = @Content(mediaType = "application/problem+json"))
  })
  public ResponseEntity<ConversationDtos.ConversationResponse> getConversation(
      @Parameter(description = "Conversation ID") @PathVariable UUID conversationId) {

    String userIdStr = UserContext.getUserId();
    if (userIdStr == null) {
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
    }
    UUID userId = UUID.fromString(userIdStr);

    Conversation conversation = conversationService.getConversationForParticipant(conversationId, userId);
    ConversationDtos.ConversationResponse response = toConversationResponse(conversation, userId);
    return ResponseEntity.ok(response);
  }

  /**
   * List user's conversations.
   */
  @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(summary = "List conversations",
      description = "Returns paginated list of user's conversations ordered by updatedAt desc.")
  @ApiResponses(value = {
      @ApiResponse(responseCode = "200", description = "List of conversations",
          content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
              schema = @Schema(implementation = ConversationDtos.ConversationPageResponse.class))),
      @ApiResponse(responseCode = "401", description = "Unauthorized",
          content = @Content(mediaType = "application/problem+json"))
  })
  public ResponseEntity<ConversationDtos.ConversationPageResponse> listConversations(
      @Parameter(description = "Cursor for pagination (updatedAt before this)") @RequestParam(required = false) String beforeSeq,
      @Parameter(description = "Cursor for pagination (updatedAt after this)") @RequestParam(required = false) String afterSeq,
      @Parameter(description = "Maximum number of results") @RequestParam(required = false) Integer limit) {

    String userIdStr = UserContext.getUserId();
    if (userIdStr == null) {
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
    }
    UUID userId = UUID.fromString(userIdStr);

    ConversationDtos.ConversationPageResponse response = conversationService.listConversations(
        userId, beforeSeq, afterSeq, limit);
    return ResponseEntity.ok(response);
  }

  /**
   * Update conversation metadata.
   */
  @PatchMapping(value = "/{conversationId}", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(summary = "Update conversation metadata",
      description = "Updates name, description, or retention policy. Admin only for groups; either participant for 1:1.")
  @ApiResponses(value = {
      @ApiResponse(responseCode = "200", description = "Conversation updated",
          content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
              schema = @Schema(implementation = ConversationDtos.ConversationResponse.class))),
      @ApiResponse(responseCode = "400", description = "Invalid retention policy",
          content = @Content(mediaType = "application/problem+json")),
      @ApiResponse(responseCode = "403", description = "Not admin (for groups)",
          content = @Content(mediaType = "application/problem+json")),
      @ApiResponse(responseCode = "404", description = "Conversation not found or not a participant",
          content = @Content(mediaType = "application/problem+json")),
      @ApiResponse(responseCode = "401", description = "Unauthorized",
          content = @Content(mediaType = "application/problem+json"))
  })
  public ResponseEntity<ConversationDtos.ConversationResponse> updateConversation(
      @Parameter(description = "Conversation ID") @PathVariable UUID conversationId,
      @Valid @RequestBody ConversationDtos.UpdateConversationRequest request) {

    String userIdStr = UserContext.getUserId();
    if (userIdStr == null) {
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
    }
    UUID userId = UUID.fromString(userIdStr);

    Conversation conversation = conversationService.updateConversation(conversationId, userId, request);
    ConversationDtos.ConversationResponse response = toConversationResponse(conversation, userId);
    return ResponseEntity.ok(response);
  }

  /**
   * Add participant to conversation.
   */
  @PostMapping(value = "/{conversationId}/participants", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(summary = "Add participant",
      description = "Adds a participant to the conversation. Admin only for groups; either participant for 1:1.")
  @ApiResponses(value = {
      @ApiResponse(responseCode = "200", description = "Participant added",
          content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
              schema = @Schema(implementation = ConversationDtos.ConversationResponse.class))),
      @ApiResponse(responseCode = "400", description = "Participant limit exceeded or already a participant",
          content = @Content(mediaType = "application/problem+json")),
      @ApiResponse(responseCode = "403", description = "Not admin or blocked by recipient",
          content = @Content(mediaType = "application/problem+json")),
      @ApiResponse(responseCode = "404", description = "Conversation not found or not a participant",
          content = @Content(mediaType = "application/problem+json")),
      @ApiResponse(responseCode = "401", description = "Unauthorized",
          content = @Content(mediaType = "application/problem+json"))
  })
  public ResponseEntity<ConversationDtos.ConversationResponse> addParticipant(
      @Parameter(description = "Conversation ID") @PathVariable UUID conversationId,
      @Valid @RequestBody ConversationDtos.AddParticipantRequest request) {

    String userIdStr = UserContext.getUserId();
    if (userIdStr == null) {
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
    }
    UUID userId = UUID.fromString(userIdStr);

    conversationService.addParticipant(conversationId, userId, request.getUserId());
    Conversation conversation = conversationService.getConversationForParticipant(conversationId, userId);
    ConversationDtos.ConversationResponse response = toConversationResponse(conversation, userId);
    return ResponseEntity.ok(response);
  }

  /**
   * Remove participant from conversation.
   */
  @DeleteMapping(value = "/{conversationId}/participants/{userId}")
  @Operation(summary = "Remove participant",
      description = "Removes a participant from the conversation. Admin only for groups.")
  @ApiResponses(value = {
      @ApiResponse(responseCode = "204", description = "Participant removed"),
      @ApiResponse(responseCode = "400", description = "Cannot remove self (use leave endpoint)",
          content = @Content(mediaType = "application/problem+json")),
      @ApiResponse(responseCode = "403", description = "Not admin",
          content = @Content(mediaType = "application/problem+json")),
      @ApiResponse(responseCode = "404", description = "Conversation not found, not a participant, or target not a participant",
          content = @Content(mediaType = "application/problem+json")),
      @ApiResponse(responseCode = "401", description = "Unauthorized",
          content = @Content(mediaType = "application/problem+json"))
  })
  public ResponseEntity<Void> removeParticipant(
      @Parameter(description = "Conversation ID") @PathVariable UUID conversationId,
      @Parameter(description = "User ID to remove") @PathVariable UUID userId) {

    String adminIdStr = UserContext.getUserId();
    if (adminIdStr == null) {
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
    }
    UUID adminId = UUID.fromString(adminIdStr);

    conversationService.removeParticipant(conversationId, adminId, userId);
    return ResponseEntity.noContent().build();
  }

  /**
   * Leave conversation.
   */
  @DeleteMapping(value = "/{conversationId}/participants/me")
  @Operation(summary = "Leave conversation",
      description = "Removes the current user from the conversation. If the last admin leaves, the oldest remaining member is promoted to admin.")
  @ApiResponses(value = {
      @ApiResponse(responseCode = "204", description = "Left conversation"),
      @ApiResponse(responseCode = "404", description = "Conversation not found or not a participant",
          content = @Content(mediaType = "application/problem+json")),
      @ApiResponse(responseCode = "401", description = "Unauthorized",
          content = @Content(mediaType = "application/problem+json"))
  })
  public ResponseEntity<Void> leaveConversation(
      @Parameter(description = "Conversation ID") @PathVariable UUID conversationId) {

    String userIdStr = UserContext.getUserId();
    if (userIdStr == null) {
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
    }
    UUID userId = UUID.fromString(userIdStr);

    conversationService.leaveConversation(conversationId, userId);
    return ResponseEntity.noContent().build();
  }

  /**
   * Request conversation record (retention exemption).
   */
  @PostMapping(value = "/{conversationId}/record-request", produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(summary = "Request conversation record",
      description = "Requests retention exemption for the conversation. Other participants must approve.")
  @ApiResponses(value = {
      @ApiResponse(responseCode = "201", description = "Record request created",
          content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
              schema = @Schema(implementation = ConversationDtos.RecordRequestResponse.class))),
      @ApiResponse(responseCode = "409", description = "Record already approved",
          content = @Content(mediaType = "application/problem+json")),
      @ApiResponse(responseCode = "404", description = "Conversation not found or not a participant",
          content = @Content(mediaType = "application/problem+json")),
      @ApiResponse(responseCode = "401", description = "Unauthorized",
          content = @Content(mediaType = "application/problem+json"))
  })
  public ResponseEntity<ConversationDtos.RecordRequestResponse> requestRecord(
      @Parameter(description = "Conversation ID") @PathVariable UUID conversationId) {

    String userIdStr = UserContext.getUserId();
    if (userIdStr == null) {
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
    }
    UUID userId = UUID.fromString(userIdStr);

    RecordRequest request = conversationService.requestRecord(conversationId, userId);
    ConversationDtos.RecordRequestResponse response = toRecordRequestResponse(request);
    return ResponseEntity.status(HttpStatus.CREATED).body(response);
  }

  /**
   * Approve record request.
   */
  @PostMapping(value = "/{conversationId}/record-request/{requestId}/approve")
  @Operation(summary = "Approve record request",
      description = "Approves a record request. If all other participants approve, retention is disabled.")
  @ApiResponses(value = {
      @ApiResponse(responseCode = "204", description = "Record request approved"),
      @ApiResponse(responseCode = "403", description = "Not a participant or cannot approve own request",
          content = @Content(mediaType = "application/problem+json")),
      @ApiResponse(responseCode = "404", description = "Conversation or request not found",
          content = @Content(mediaType = "application/problem+json")),
      @ApiResponse(responseCode = "401", description = "Unauthorized",
          content = @Content(mediaType = "application/problem+json"))
  })
  public ResponseEntity<Void> approveRecord(
      @Parameter(description = "Conversation ID") @PathVariable UUID conversationId,
      @Parameter(description = "Record request ID") @PathVariable UUID requestId) {

    String userIdStr = UserContext.getUserId();
    if (userIdStr == null) {
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
    }
    UUID userId = UUID.fromString(userIdStr);

    conversationService.approveRecord(conversationId, requestId, userId);
    return ResponseEntity.noContent().build();
  }

  /**
   * Decline record request.
   */
  @PostMapping(value = "/{conversationId}/record-request/{requestId}/decline")
  @Operation(summary = "Decline record request",
      description = "Declines a record request.")
  @ApiResponses(value = {
      @ApiResponse(responseCode = "204", description = "Record request declined"),
      @ApiResponse(responseCode = "403", description = "Not a participant or cannot decline own request",
          content = @Content(mediaType = "application/problem+json")),
      @ApiResponse(responseCode = "404", description = "Conversation or request not found",
          content = @Content(mediaType = "application/problem+json")),
      @ApiResponse(responseCode = "401", description = "Unauthorized",
          content = @Content(mediaType = "application/problem+json"))
  })
  public ResponseEntity<Void> declineRecord(
      @Parameter(description = "Conversation ID") @PathVariable UUID conversationId,
      @Parameter(description = "Record request ID") @PathVariable UUID requestId) {

    String userIdStr = UserContext.getUserId();
    if (userIdStr == null) {
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
    }
    UUID userId = UUID.fromString(userIdStr);

    conversationService.declineRecord(conversationId, requestId, userId);
    return ResponseEntity.noContent().build();
  }

  /**
   * Revoke record (retention exemption).
   */
  @DeleteMapping(value = "/{conversationId}/record")
  @Operation(summary = "Revoke conversation record",
      description = "Revokes the retention exemption. Retention policy resumes for future messages.")
  @ApiResponses(value = {
      @ApiResponse(responseCode = "204", description = "Record revoked"),
      @ApiResponse(responseCode = "404", description = "Conversation not found or not a participant",
          content = @Content(mediaType = "application/problem+json")),
      @ApiResponse(responseCode = "401", description = "Unauthorized",
          content = @Content(mediaType = "application/problem+json"))
  })
  public ResponseEntity<Void> revokeRecord(
      @Parameter(description = "Conversation ID") @PathVariable UUID conversationId) {

    String userIdStr = UserContext.getUserId();
    if (userIdStr == null) {
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
    }
    UUID userId = UUID.fromString(userIdStr);

    conversationService.revokeRecord(conversationId, userId);
    return ResponseEntity.noContent().build();
  }

  // Helper methods

  private ConversationDtos.ConversationResponse toConversationResponse(Conversation conversation, UUID currentUserId) {
    List<ConversationDtos.ConversationResponse.ParticipantInfo> participants = conversation.getMemberships().stream()
        .map(m -> ConversationDtos.ConversationResponse.ParticipantInfo.builder()
            .userId(m.getUserId())
            .role(m.getRole().name())
            .joinedAt(m.getJoinedAt().toString())
            .displayName("") // Would be populated from user-service
            .avatarUrl("")
            .build())
        .collect(Collectors.toList());

    return ConversationDtos.ConversationResponse.builder()
        .conversationId(conversation.getId())
        .type(conversation.getType().name())
        .name(conversation.getName())
        .description(conversation.getDescription())
        .participants(participants)
        .retentionPolicy(conversation.getRetentionPolicy())
        .recordStatus(conversation.getRecordStatus().name())
        .createdAt(conversation.getCreatedAt().toString())
        .updatedAt(conversation.getUpdatedAt().toString())
        .lastMessagePreview(null) // Would be populated from message events
        .build();
  }

  private ConversationDtos.RecordRequestResponse toRecordRequestResponse(RecordRequest request) {
    return ConversationDtos.RecordRequestResponse.builder()
        .requestId(request.getId())
        .conversationId(request.getConversation().getId())
        .requesterId(request.getRequesterId())
        .status(request.getStatus().name())
        .createdAt(request.getCreatedAt().toString())
        .resolvedAt(request.getResolvedAt() != null ? request.getResolvedAt().toString() : null)
        .build();
  }
}