package io.phoenixseal.conversation;

import io.phoenixseal.conversation.client.UserServiceClient;
import io.phoenixseal.conversation.event.ConversationEvents;
import io.phoenixseal.conversation.event.EventPublisher;
import io.phoenixseal.conversation.model.RetentionPolicy;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.ResponseEntity;

/**
 * Test configuration with mocked dependencies.
 */
@TestConfiguration
public class TestConfig {

  @Bean
  @Primary
  public UserServiceClient userServiceClient() {
    return new UserServiceClient() {
      @Override
      public ResponseEntity<UserServiceClient.ContactStatusResponse> getContactStatus(java.util.UUID contactUserId, java.util.UUID currentUserId) {
        return ResponseEntity.ok(new UserServiceClient.ContactStatusResponse("ACCEPTED", false));
      }

      @Override
      public ResponseEntity<UserServiceClient.BlockCheckResponse> checkBlock(java.util.UUID userId, java.util.UUID currentUserId) {
        return ResponseEntity.ok(new UserServiceClient.BlockCheckResponse(false));
      }

      @Override
      public ResponseEntity<UserServiceClient.UserProfileResponse> getUserProfile(java.util.UUID userId, java.util.UUID currentUserId) {
        return ResponseEntity.ok(new UserServiceClient.UserProfileResponse(userId, "Test User", null));
      }
    };
  }

  @Bean
  @Primary
  public EventPublisher eventPublisher() {
    return new EventPublisher(null, "conversation") {
      @Override
      public void publishConversationCreated(ConversationEvents.ConversationCreatedV1 payload) {}

      @Override
      public void publishConversationUpdated(ConversationEvents.ConversationUpdatedV1 payload) {}

      @Override
      public void publishRetentionUpdated(ConversationEvents.ConversationRetentionUpdatedV1 payload) {}

      @Override
      public void publishParticipantAdded(ConversationEvents.ParticipantAddedV1 payload) {}

      @Override
      public void publishParticipantRemoved(ConversationEvents.ParticipantRemovedV1 payload) {}

      @Override
      public void publishParticipantLeft(ConversationEvents.ParticipantLeftV1 payload) {}

      @Override
      public void publishRecordRequested(ConversationEvents.ConversationRecordRequestedV1 payload) {}

      @Override
      public void publishRecordApproved(ConversationEvents.ConversationRecordApprovedV1 payload) {}

      @Override
      public void publishRecordDeclined(ConversationEvents.ConversationRecordDeclinedV1 payload) {}

      @Override
      public void publishRecordRevoked(ConversationEvents.ConversationRecordRevokedV1 payload) {}

      @Override
      public void publishCreateBlocked(ConversationEvents.ConversationCreateBlockedV1 payload) {}
    };
  }
}