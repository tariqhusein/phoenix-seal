package io.phoenixseal.conversation.web;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.phoenixseal.conversation.model.RetentionPolicy;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Request/Response DTOs for conversation endpoints.
 */
public class ConversationDtos {

  /**
   * Request to create a conversation.
   */
  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  public static class CreateConversationRequest {
    @NotNull(message = "Conversation type is required")
    @JsonProperty("type")
    private Type type;

    @NotNull(message = "Participants list is required")
    @Size(min = 1, message = "At least one participant required")
    @JsonProperty("participants")
    private List<UUID> participants;

    @Size(max = 200, message = "Name must not exceed 200 characters")
    @JsonProperty("name")
    private String name;

    @JsonProperty("description")
    private String description;
  }

  /**
   * Conversation types.
   */
  public enum Type {
    ONE_TO_ONE,
    GROUP
  }

  /**
   * Request to update conversation metadata.
   */
  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  public static class UpdateConversationRequest {
    @Size(max = 200, message = "Name must not exceed 200 characters")
    @JsonProperty("name")
    private String name;

    @JsonProperty("description")
    private String description;

    @Valid
    @JsonProperty("retentionPolicy")
    private RetentionPolicy retentionPolicy;
  }

  /**
   * Request to add a participant.
   */
  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  public static class AddParticipantRequest {
    @NotNull(message = "User ID is required")
    @JsonProperty("userId")
    private UUID userId;
  }

  /**
   * Response for conversation details.
   */
  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  public static class ConversationResponse {
    @JsonProperty("conversationId")
    private UUID conversationId;

    @JsonProperty("type")
    private String type;

    @JsonProperty("name")
    private String name;

    @JsonProperty("description")
    private String description;

    @JsonProperty("participants")
    private List<ParticipantInfo> participants;

    @JsonProperty("retentionPolicy")
    private RetentionPolicy retentionPolicy;

    @JsonProperty("recordStatus")
    private String recordStatus;

    @JsonProperty("createdAt")
    private String createdAt;

    @JsonProperty("updatedAt")
    private String updatedAt;

    @JsonProperty("lastMessagePreview")
    private LastMessagePreview lastMessagePreview;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ParticipantInfo {
      @JsonProperty("userId")
      private UUID userId;

      @JsonProperty("role")
      private String role;

      @JsonProperty("joinedAt")
      private String joinedAt;

      @JsonProperty("displayName")
      private String displayName;

      @JsonProperty("avatarUrl")
      private String avatarUrl;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LastMessagePreview {
      @JsonProperty("messageId")
      private UUID messageId;

      @JsonProperty("senderUserId")
      private UUID senderUserId;

      @JsonProperty("contentType")
      private String contentType;

      @JsonProperty("createdAt")
      private String createdAt;
    }
  }

  /**
   * Response for conversation list item.
   */
  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  public static class ConversationListItem {
    @JsonProperty("conversationId")
    private UUID conversationId;

    @JsonProperty("type")
    private String type;

    @JsonProperty("name")
    private String name;

    @JsonProperty("participants")
    private List<ParticipantInfo> participants;

    @JsonProperty("retentionPolicy")
    private RetentionPolicy retentionPolicy;

    @JsonProperty("recordStatus")
    private String recordStatus;

    @JsonProperty("updatedAt")
    private String updatedAt;

    @JsonProperty("lastMessagePreview")
    private LastMessagePreview lastMessagePreview;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ParticipantInfo {
      @JsonProperty("userId")
      private UUID userId;

      @JsonProperty("role")
      private String role;

      @JsonProperty("displayName")
      private String displayName;

      @JsonProperty("avatarUrl")
      private String avatarUrl;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LastMessagePreview {
      @JsonProperty("messageId")
      private UUID messageId;

      @JsonProperty("senderUserId")
      private UUID senderUserId;

      @JsonProperty("contentType")
      private String contentType;

      @JsonProperty("createdAt")
      private String createdAt;
    }
  }

  /**
   * Paginated conversation list response.
   */
  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  public static class ConversationPageResponse {
    @JsonProperty("conversations")
    private List<ConversationListItem> conversations;

    @JsonProperty("hasMore")
    private boolean hasMore;

    @JsonProperty("nextCursor")
    private String nextCursor;
  }

  /**
   * Record request response.
   */
  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  public static class RecordRequestResponse {
    @JsonProperty("requestId")
    private UUID requestId;

    @JsonProperty("conversationId")
    private UUID conversationId;

    @JsonProperty("requesterId")
    private UUID requesterId;

    @JsonProperty("status")
    private String status;

    @JsonProperty("createdAt")
    private String createdAt;

    @JsonProperty("resolvedAt")
    private String resolvedAt;
  }
}