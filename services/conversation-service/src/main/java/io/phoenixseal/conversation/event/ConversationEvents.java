package io.phoenixseal.conversation.event;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import io.phoenixseal.conversation.model.RetentionPolicy;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Event payloads for conversation service events.
 */
public class ConversationEvents {

  /**
   * Payload for conversation.created.v1 event.
   */
  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  @JsonPropertyOrder({
      "conversationId", "type", "participants", "createdBy", "retentionPolicy"
  })
  public static class ConversationCreatedV1 {
    @JsonProperty("conversationId")
    private UUID conversationId;

    @JsonProperty("type")
    private String type; // ONE_TO_ONE, GROUP

    @JsonProperty("participants")
    private List<ParticipantInfo> participants;

    @JsonProperty("createdBy")
    private UUID createdBy;

    @JsonProperty("retentionPolicy")
    private RetentionPolicy retentionPolicy;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ParticipantInfo {
      /**
       * Participant information for conversation events.
       */
      @JsonProperty("userId")
      private UUID userId;

      @JsonProperty("role")
      private String role; // MEMBER, ADMIN
    }
  }

  /**
   * Payload for conversation.updated.v1 event.
   */
  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  @JsonPropertyOrder({
      "conversationId", "changedFields", "participants"
  })
  public static class ConversationUpdatedV1 {
    @JsonProperty("conversationId")
    private UUID conversationId;

    @JsonProperty("changedFields")
    private List<String> changedFields;

    @JsonProperty("participants")
    private List<ParticipantInfo> participants;

    /**
     * Participant information for conversation events.
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ParticipantInfo {
      @JsonProperty("userId")
      private UUID userId;

      @JsonProperty("role")
      private String role;
    }
  }

  /**
   * Payload for conversation.retention.updated.v1 event.
   */
  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  @JsonPropertyOrder({
      "conversationId", "retentionPolicy"
  })
  public static class ConversationRetentionUpdatedV1 {
    @JsonProperty("conversationId")
    private UUID conversationId;

    @JsonProperty("retentionPolicy")
    private RetentionPolicy retentionPolicy;
  }

  /**
   * Payload for participant.added.v1 event.
   */
  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  @JsonPropertyOrder({
      "conversationId", "userId", "role"
  })
  public static class ParticipantAddedV1 {
    @JsonProperty("conversationId")
    private UUID conversationId;

    @JsonProperty("userId")
    private UUID userId;

    @JsonProperty("role")
    private String role;
  }

  /**
   * Payload for participant.removed.v1 event.
   */
  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  @JsonPropertyOrder({
      "conversationId", "userId"
  })
  public static class ParticipantRemovedV1 {
    @JsonProperty("conversationId")
    private UUID conversationId;

    @JsonProperty("userId")
    private UUID userId;
  }

  /**
   * Payload for participant.left.v1 event.
   */
  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  @JsonPropertyOrder({
      "conversationId", "userId"
  })
  public static class ParticipantLeftV1 {
    @JsonProperty("conversationId")
    private UUID conversationId;

    @JsonProperty("userId")
    private UUID userId;
  }

  /**
   * Payload for conversation.record.requested.v1 event.
   */
  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  @JsonPropertyOrder({
      "conversationId", "requestId", "requesterId"
  })
  public static class ConversationRecordRequestedV1 {
    @JsonProperty("conversationId")
    private UUID conversationId;

    @JsonProperty("requestId")
    private UUID requestId;

    @JsonProperty("requesterId")
    private UUID requesterId;
  }

  /**
   * Payload for conversation.record.approved.v1 event.
   */
  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  @JsonPropertyOrder({
      "conversationId", "requestId", "approverId"
  })
  public static class ConversationRecordApprovedV1 {
    @JsonProperty("conversationId")
    private UUID conversationId;

    @JsonProperty("requestId")
    private UUID requestId;

    @JsonProperty("approverId")
    private UUID approverId;
  }

  /**
   * Payload for conversation.record.declined.v1 event.
   */
  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  @JsonPropertyOrder({
      "conversationId", "requestId", "declinerId"
  })
  public static class ConversationRecordDeclinedV1 {
    @JsonProperty("conversationId")
    private UUID conversationId;

    @JsonProperty("requestId")
    private UUID requestId;

    @JsonProperty("declinerId")
    private UUID declinerId;
  }

  /**
   * Payload for conversation.record.revoked.v1 event.
   */
  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  @JsonPropertyOrder({
      "conversationId", "revokerId"
  })
  public static class ConversationRecordRevokedV1 {
    @JsonProperty("conversationId")
    private UUID conversationId;

    @JsonProperty("revokerId")
    private UUID revokerId;
  }

  /**
   * Payload for conversation.create.blocked.v1 event (when creation fails due to block).
   */
  @Data
  @Builder
  @NoArgsConstructor
  @AllArgsConstructor
  @JsonPropertyOrder({
      "conversationId", "blockerId", "blockedId"
  })
  public static class ConversationCreateBlockedV1 {
    @JsonProperty("conversationId")
    private UUID conversationId;

    @JsonProperty("blockerId")
    private UUID blockerId;

    @JsonProperty("blockedId")
    private UUID blockedId;
  }
}