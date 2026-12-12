package io.phoenixseal.conversation.event;

import io.phoenixseal.common.CorrelationIdHolder;
import io.phoenixseal.conversation.model.RetentionPolicy;
import io.phoenixseal.contracts.event.EventEnvelope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for EventPublisher.
 */
@ExtendWith(MockitoExtension.class)
class EventPublisherTest {

    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    @Mock
    private SendResult<String, String> sendResult;

    @Mock
    private org.apache.kafka.clients.producer.RecordMetadata recordMetadata;

    private EventPublisher eventPublisher;

    private UUID conversationId;
    private UUID userId;
    private String topicPrefix = "conversation";

    @BeforeEach
    void setUp() {
        eventPublisher = new EventPublisher(kafkaTemplate, topicPrefix);

        conversationId = UUID.randomUUID();
        userId = UUID.randomUUID();

        CompletableFuture<SendResult<String, String>> future = CompletableFuture.completedFuture(sendResult);
        when(sendResult.getRecordMetadata()).thenReturn(recordMetadata);
        when(recordMetadata.partition()).thenReturn(0);
        when(recordMetadata.offset()).thenReturn(0L);
        when(kafkaTemplate.send(anyString(), anyString(), anyString())).thenReturn(future);
    }

    @Test
    void publishConversationCreated_publishesEvent() {
        // Given
        var payload = ConversationEvents.ConversationCreatedV1.builder()
                .conversationId(conversationId)
                .type("ONE_TO_ONE")
                .participants(List.of())
                .createdBy(userId)
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .build();

        // When
        eventPublisher.publishConversationCreated(payload);

        // Then
        ArgumentCaptor<String> topicCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> jsonCaptor = ArgumentCaptor.forClass(String.class);
        verify(kafkaTemplate).send(topicCaptor.capture(), keyCaptor.capture(), jsonCaptor.capture());

        assertEquals("conversation.conversation.created.v1", topicCaptor.getValue());
        assertEquals(conversationId.toString(), keyCaptor.getValue());
        assertTrue(jsonCaptor.getValue().contains("conversation.created"));
        assertTrue(jsonCaptor.getValue().contains(conversationId.toString()));
    }

    @Test
    void publishConversationUpdated_publishesEvent() {
        // Given
        var payload = ConversationEvents.ConversationUpdatedV1.builder()
                .conversationId(conversationId)
                .changedFields(List.of("name"))
                .participants(List.of())
                .build();

        // When
        eventPublisher.publishConversationUpdated(payload);

        // Then
        ArgumentCaptor<String> topicCaptor = ArgumentCaptor.forClass(String.class);
        verify(kafkaTemplate).send(topicCaptor.capture(), anyString(), anyString());
        assertEquals("conversation.conversation.updated.v1", topicCaptor.getValue());
    }

    @Test
    void publishRetentionUpdated_publishesEvent() {
        // Given
        var payload = ConversationEvents.ConversationRetentionUpdatedV1.builder()
                .conversationId(conversationId)
                .retentionPolicy(RetentionPolicy.timeBased(30))
                .build();

        // When
        eventPublisher.publishRetentionUpdated(payload);

        // Then
        ArgumentCaptor<String> topicCaptor = ArgumentCaptor.forClass(String.class);
        verify(kafkaTemplate).send(topicCaptor.capture(), anyString(), anyString());
        assertEquals("conversation.conversation.retention.updated.v1", topicCaptor.getValue());
    }

    @Test
    void publishParticipantAdded_publishesEvent() {
        // Given
        var payload = ConversationEvents.ParticipantAddedV1.builder()
                .conversationId(conversationId)
                .userId(userId)
                .role("MEMBER")
                .build();

        // When
        eventPublisher.publishParticipantAdded(payload);

        // Then
        ArgumentCaptor<String> topicCaptor = ArgumentCaptor.forClass(String.class);
        verify(kafkaTemplate).send(topicCaptor.capture(), anyString(), anyString());
        assertEquals("conversation.conversation.participant.added.v1", topicCaptor.getValue());
    }

    @Test
    void publishParticipantRemoved_publishesEvent() {
        // Given
        var payload = ConversationEvents.ParticipantRemovedV1.builder()
                .conversationId(conversationId)
                .userId(userId)
                .build();

        // When
        eventPublisher.publishParticipantRemoved(payload);

        // Then
        ArgumentCaptor<String> topicCaptor = ArgumentCaptor.forClass(String.class);
        verify(kafkaTemplate).send(topicCaptor.capture(), anyString(), anyString());
        assertEquals("conversation.conversation.participant.removed.v1", topicCaptor.getValue());
    }

    @Test
    void publishParticipantLeft_publishesEvent() {
        // Given
        var payload = ConversationEvents.ParticipantLeftV1.builder()
                .conversationId(conversationId)
                .userId(userId)
                .build();

        // When
        eventPublisher.publishParticipantLeft(payload);

        // Then
        ArgumentCaptor<String> topicCaptor = ArgumentCaptor.forClass(String.class);
        verify(kafkaTemplate).send(topicCaptor.capture(), anyString(), anyString());
        assertEquals("conversation.conversation.participant.left.v1", topicCaptor.getValue());
    }

    @Test
    void publishRecordRequested_publishesEvent() {
        // Given
        UUID requestId = UUID.randomUUID();
        var payload = ConversationEvents.ConversationRecordRequestedV1.builder()
                .conversationId(conversationId)
                .requestId(requestId)
                .requesterId(userId)
                .build();

        // When
        eventPublisher.publishRecordRequested(payload);

        // Then
        ArgumentCaptor<String> topicCaptor = ArgumentCaptor.forClass(String.class);
        verify(kafkaTemplate).send(topicCaptor.capture(), anyString(), anyString());
        assertEquals("conversation.conversation.record.requested.v1", topicCaptor.getValue());
    }

    @Test
    void publishRecordApproved_publishesEvent() {
        // Given
        UUID requestId = UUID.randomUUID();
        UUID approverId = UUID.randomUUID();
        var payload = ConversationEvents.ConversationRecordApprovedV1.builder()
                .conversationId(conversationId)
                .requestId(requestId)
                .approverId(approverId)
                .build();

        // When
        eventPublisher.publishRecordApproved(payload);

        // Then
        ArgumentCaptor<String> topicCaptor = ArgumentCaptor.forClass(String.class);
        verify(kafkaTemplate).send(topicCaptor.capture(), anyString(), anyString());
        assertEquals("conversation.conversation.record.approved.v1", topicCaptor.getValue());
    }

    @Test
    void publishRecordDeclined_publishesEvent() {
        // Given
        UUID requestId = UUID.randomUUID();
        UUID declinerId = UUID.randomUUID();
        var payload = ConversationEvents.ConversationRecordDeclinedV1.builder()
                .conversationId(conversationId)
                .requestId(requestId)
                .declinerId(declinerId)
                .build();

        // When
        eventPublisher.publishRecordDeclined(payload);

        // Then
        ArgumentCaptor<String> topicCaptor = ArgumentCaptor.forClass(String.class);
        verify(kafkaTemplate).send(topicCaptor.capture(), anyString(), anyString());
        assertEquals("conversation.conversation.record.declined.v1", topicCaptor.getValue());
    }

    @Test
    void publishRecordRevoked_publishesEvent() {
        // Given
        UUID revokerId = UUID.randomUUID();
        var payload = ConversationEvents.ConversationRecordRevokedV1.builder()
                .conversationId(conversationId)
                .revokerId(revokerId)
                .build();

        // When
        eventPublisher.publishRecordRevoked(payload);

        // Then
        ArgumentCaptor<String> topicCaptor = ArgumentCaptor.forClass(String.class);
        verify(kafkaTemplate).send(topicCaptor.capture(), anyString(), anyString());
        assertEquals("conversation.conversation.record.revoked.v1", topicCaptor.getValue());
    }

    @Test
    void publishCreateBlocked_publishesEvent() {
        // Given
        UUID blockerId = UUID.randomUUID();
        UUID blockedId = UUID.randomUUID();
        var payload = ConversationEvents.ConversationCreateBlockedV1.builder()
                .conversationId(conversationId)
                .blockerId(blockerId)
                .blockedId(blockedId)
                .build();

        // When
        eventPublisher.publishCreateBlocked(payload);

        // Then
        ArgumentCaptor<String> topicCaptor = ArgumentCaptor.forClass(String.class);
        verify(kafkaTemplate).send(topicCaptor.capture(), anyString(), anyString());
        assertEquals("conversation.conversation.create.blocked.v1", topicCaptor.getValue());
    }
}