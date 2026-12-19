package io.phoenixseal.conversation.web;

import io.phoenixseal.conversation.service.ConversationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal REST controller for conversation service. These endpoints are only accessible by other
 * services via internal network. Requires X-Internal-Requester header for authentication.
 */
@RestController
@RequestMapping("/internal/conversations")
@Tag(
    name = "Internal Conversations",
    description = "Internal endpoints for service-to-service communication")
public class InternalConversationController {

  private final ConversationService conversationService;

  public InternalConversationController(ConversationService conversationService) {
    this.conversationService = conversationService;
  }

  /**
   * Gets participant user IDs for a conversation. Internal endpoint - requires X-Internal-Requester
   * header.
   *
   * @param conversationId the conversation ID
   * @param requester the internal requester identifier
   * @return sorted list of participant user IDs
   */
  @GetMapping(value = "/{conversationId}/participants", produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(
      summary = "Get conversation participants (internal)",
      description =
          "Returns sorted list of participant user IDs for the conversation. Internal use"
              + " only.")
  @ApiResponses(
      value = {
        @ApiResponse(
            responseCode = "200",
            description = "Participant list",
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = List.class))),
        @ApiResponse(
            responseCode = "400",
            description = "Missing or invalid X-Internal-Requester header",
            content = @Content(mediaType = "application/problem+json")),
        @ApiResponse(
            responseCode = "404",
            description = "Conversation not found",
            content = @Content(mediaType = "application/problem+json")),
        @ApiResponse(
            responseCode = "401",
            description = "Unauthorized",
            content = @Content(mediaType = "application/problem+json"))
      })
  public ResponseEntity<List<String>> getParticipantIds(
      @Parameter(description = "Conversation ID") @PathVariable UUID conversationId,
      @Parameter(description = "Internal requester identifier")
          @RequestHeader("X-Internal-Requester")
          String requester) {

    if (requester == null || requester.isBlank()) {
      return ResponseEntity.badRequest().build();
    }

    List<String> participantIds = conversationService.getParticipantIds(conversationId);
    if (participantIds == null) {
      return ResponseEntity.notFound().build();
    }

    return ResponseEntity.ok(participantIds);
  }
}
