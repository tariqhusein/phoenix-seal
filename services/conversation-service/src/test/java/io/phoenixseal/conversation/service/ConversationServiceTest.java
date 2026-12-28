package io.phoenixseal.conversation.service;

import io.phoenixseal.conversation.client.UserServiceClient;
import io.phoenixseal.conversation.entity.Conversation;
import io.phoenixseal.conversation.entity.ConversationConfig;
import io.phoenixseal.conversation.entity.Membership;
import io.phoenixseal.conversation.entity.RecordRequest;
import io.phoenixseal.conversation.event.ConversationEvents;
import io.phoenixseal.conversation.event.EventPublisher;
import io.phoenixseal.conversation.exception.ConversationException;
import io.phoenixseal.conversation.model.RetentionPolicy;
import io.phoenixseal.conversation.repository.ConversationConfigRepository;
import io.phoenixseal.conversation.repository.ConversationRepository;
import io.phoenixseal.conversation.repository.MembershipRepository;
import io.phoenixseal.conversation.repository.RecordRequestRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import io.phoenixseal.conversation.web.ConversationDtos;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.*;

/**
 * Unit tests for ConversationService.
 */
@ExtendWith(MockitoExtension.class)
class ConversationServiceTest {

    @Mock
    private ConversationRepository conversationRepository;

    @Mock
    private MembershipRepository membershipRepository;

    @Mock
    private RecordRequestRepository recordRequestRepository;

    @Mock
    private ConversationConfigRepository configRepository;

    @Mock
    private UserServiceClient userServiceClient;

    @Mock
    private EventPublisher eventPublisher;

    private ConversationService conversationService;

    private UUID userId;
    private UUID participantId;
    private UUID conversationId;

    @BeforeEach
    void setUp() {
        conversationService = new ConversationService(
                conversationRepository,
                membershipRepository,
                recordRequestRepository,
                configRepository,
                userServiceClient,
                eventPublisher
        );

        userId = UUID.randomUUID();
        participantId = UUID.randomUUID();
        conversationId = UUID.randomUUID();
    }

    @Test
    void createOneToOne_validParticipants_createsConversation() {
        // Given
        when(configRepository.findByKey("default_participant_limit"))
                .thenReturn(Optional.of(new ConversationConfig("default_participant_limit", "20")));
        when(userServiceClient.getContactStatus(any(), any()))
                .thenReturn(org.springframework.http.ResponseEntity.ok(
                        new UserServiceClient.ContactStatusResponse("ACCEPTED", false)));
        when(userServiceClient.checkBlock(any(), any()))
                .thenReturn(org.springframework.http.ResponseEntity.ok(
                        new UserServiceClient.BlockCheckResponse(false)));

        Conversation savedConversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.ONE_TO_ONE)
                .participantLimit(20)
                .createdBy(userId)
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        when(conversationRepository.save(any(Conversation.class)))
                .thenAnswer(invocation -> {
                    Conversation c = invocation.getArgument(0);
                    c.setId(conversationId);
                    return c;
                });

        // When
        Conversation result = conversationService.createOneToOne(userId, participantId);

        // Then
        assertNotNull(result);
        assertEquals(Conversation.ConversationType.ONE_TO_ONE, result.getType());
        assertEquals(userId, result.getCreatedBy());
        verify(conversationRepository).save(any(Conversation.class));
        verify(membershipRepository, times(2)).save(any(Membership.class));
        verify(eventPublisher).publishConversationCreated(any(ConversationEvents.ConversationCreatedV1.class));
    }

    @Test
    void createOneToOne_sameUser_throwsException() {
        assertThrows(ConversationException.class,
                () -> conversationService.createOneToOne(userId, userId));
    }

    @Test
    void createOneToOne_contactPendingWithMutualApproval_throwsException() {
        when(userServiceClient.getContactStatus(any(), any()))
                .thenReturn(org.springframework.http.ResponseEntity.ok(
                        new UserServiceClient.ContactStatusResponse("PENDING", true)));

        assertThrows(ConversationException.class,
                () -> conversationService.createOneToOne(userId, participantId));
    }

    @Test
    void createOneToOne_blockedByRecipient_throwsException() {
        when(userServiceClient.getContactStatus(any(), any()))
                .thenReturn(org.springframework.http.ResponseEntity.ok(
                        new UserServiceClient.ContactStatusResponse("ACCEPTED", false)));
        when(userServiceClient.checkBlock(any(), any()))
                .thenReturn(org.springframework.http.ResponseEntity.ok(
                        new UserServiceClient.BlockCheckResponse(true)));

        assertThrows(ConversationException.class,
                () -> conversationService.createOneToOne(userId, participantId));
    }

    @Test
    void createGroup_validParticipants_createsConversation() {
        // Given
        when(configRepository.findByKey("default_participant_limit"))
                .thenReturn(Optional.of(new ConversationConfig("default_participant_limit", "20")));
        when(userServiceClient.checkBlock(any(), any()))
                .thenReturn(org.springframework.http.ResponseEntity.ok(
                        new UserServiceClient.BlockCheckResponse(false)));

        List<UUID> participants = List.of(UUID.randomUUID(), UUID.randomUUID());

        Conversation savedConversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(userId)
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        when(conversationRepository.save(any(Conversation.class)))
                .thenAnswer(invocation -> {
                    Conversation c = invocation.getArgument(0);
                    c.setId(conversationId);
                    return c;
                });

        // When
        Conversation result = conversationService.createGroup(userId, participants, "Test Group", "Description");

        // Then
        assertNotNull(result);
        assertEquals(Conversation.ConversationType.GROUP, result.getType());
        assertEquals("Test Group", result.getName());
        assertEquals(userId, result.getCreatedBy());
        verify(conversationRepository).save(any(Conversation.class));
        verify(membershipRepository, times(3)).save(any(Membership.class));
        verify(eventPublisher).publishConversationCreated(any(ConversationEvents.ConversationCreatedV1.class));
    }

    @Test
    void createGroup_insufficientParticipants_throwsException() {
        // No configRepository stub needed - exception thrown before config lookup
        List<UUID> participants = List.of();

        assertThrows(ConversationException.class,
                () -> conversationService.createGroup(userId, participants, "Test", "Desc"));
    }

    @Test
    void createGroup_singleParticipantPlusCreator_createsGroup() {
        when(configRepository.findByKey("default_participant_limit"))
                .thenReturn(Optional.of(new ConversationConfig("default_participant_limit", "20")));
        when(userServiceClient.checkBlock(any(), any()))
                .thenReturn(org.springframework.http.ResponseEntity.ok(
                        new UserServiceClient.BlockCheckResponse(false)));

        List<UUID> participants = List.of(UUID.randomUUID());
        when(conversationRepository.save(any(Conversation.class)))
                .thenAnswer(invocation -> {
                    Conversation c = invocation.getArgument(0);
                    c.setId(conversationId);
                    return c;
                });

        Conversation result = conversationService.createGroup(userId, participants, "Pair", null);

        assertNotNull(result);
        assertEquals(2, result.getMemberships().size());
        verify(membershipRepository, times(2)).save(any(Membership.class));
    }

    @Test
    void createGroup_exceedsLimit_throwsException() {
        when(configRepository.findByKey("default_participant_limit"))
                .thenReturn(Optional.of(new ConversationConfig("default_participant_limit", "20")));

        List<UUID> participants = java.util.stream.IntStream.range(0, 21)
                .mapToObj(i -> UUID.randomUUID())
                .toList();

        assertThrows(ConversationException.class,
                () -> conversationService.createGroup(userId, participants, "Test", "Desc"));
    }

    @Test
    void createGroup_creatorInParticipants_throwsException() {
        // No configRepository stub needed - exception thrown before config lookup
        List<UUID> participants = List.of(userId, UUID.randomUUID());

        assertThrows(ConversationException.class,
                () -> conversationService.createGroup(userId, participants, "Test", "Desc"));
    }

    @Test
    void updateConversation_retentionPolicyValidation_validTimeBased() {
        // Given
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(userId)
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        Membership membership = Membership.builder()
                .conversation(conversation)
                .userId(userId)
                .role(Membership.Role.ADMIN)
                .build();

        conversation.getMemberships().add(membership);

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));
        when(conversationRepository.save(any(Conversation.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // When
        RetentionPolicy newPolicy = RetentionPolicy.timeBased(30);
        var request = io.phoenixseal.conversation.web.ConversationDtos.UpdateConversationRequest.builder()
                .retentionPolicy(newPolicy)
                .build();

        Conversation result = conversationService.updateConversation(conversationId, userId, request);

        // Then
        assertEquals(RetentionPolicy.Type.TIME_BASED, result.getRetentionPolicy().getRetentionType());
        assertEquals(30, ((RetentionPolicy.TimeBasedRetentionPolicy) result.getRetentionPolicy()).getTtlDays());
        verify(eventPublisher).publishRetentionUpdated(any(ConversationEvents.ConversationRetentionUpdatedV1.class));
    }

    @Test
    void updateConversation_retentionPolicyValidation_invalidTtlDays() {
        // Given
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(userId)
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        Membership membership = Membership.builder()
                .conversation(conversation)
                .userId(userId)
                .role(Membership.Role.ADMIN)
                .build();

        conversation.getMemberships().add(membership);

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));

        // When
        RetentionPolicy invalidPolicy = RetentionPolicy.timeBased(500);
        var request = io.phoenixseal.conversation.web.ConversationDtos.UpdateConversationRequest.builder()
                .retentionPolicy(invalidPolicy)
                .build();

        // Then
        assertThrows(ConversationException.class,
                () -> conversationService.updateConversation(conversationId, userId, request));
    }

    @Test
    void addParticipant_exceedsLimit_throwsException() {
        // Given
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(userId)
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        Membership adminMembership = Membership.builder()
                .conversation(conversation)
                .userId(userId)
                .role(Membership.Role.ADMIN)
                .build();

        conversation.getMemberships().add(adminMembership);

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));
        when(membershipRepository.countByConversation(conversation))
                .thenReturn(20L);

        UUID newParticipantId = UUID.randomUUID();

        // When/Then
        assertThrows(ConversationException.class,
                () -> conversationService.addParticipant(conversationId, userId, newParticipantId));
    }

    @Test
    void leaveConversation_lastAdminPromotesOldestMember() {
        // Given
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(userId)
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        UUID otherMemberId = UUID.randomUUID();
        Membership adminMembership = Membership.builder()
                .conversation(conversation)
                .userId(userId)
                .role(Membership.Role.ADMIN)
                .joinedAt(OffsetDateTime.now().minusDays(2))
                .build();

        Membership otherMembership = Membership.builder()
                .conversation(conversation)
                .userId(otherMemberId)
                .role(Membership.Role.MEMBER)
                .joinedAt(OffsetDateTime.now().minusDays(1))
                .build();

        conversation.getMemberships().add(adminMembership);
        conversation.getMemberships().add(otherMembership);

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));
        when(membershipRepository.findByConversationAndRole(conversation, Membership.Role.ADMIN))
                .thenReturn(List.of());
        when(membershipRepository.findOldestMembersExcluding(conversation, userId))
                .thenReturn(List.of(otherMembership));
        when(conversationRepository.save(any(Conversation.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // When
        conversationService.leaveConversation(conversationId, userId);

        // Then
        assertEquals(Membership.Role.ADMIN, otherMembership.getRole());
        verify(membershipRepository).save(otherMembership);
        verify(eventPublisher).publishParticipantLeft(any(ConversationEvents.ParticipantLeftV1.class));
    }

    @Test
    void requestRecord_alreadyApproved_throwsException() {
        // Given
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(userId)
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        Membership membership = Membership.builder()
                .conversation(conversation)
                .userId(userId)
                .role(Membership.Role.MEMBER)
                .build();

        conversation.getMemberships().add(membership);

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));
        when(membershipRepository.isParticipant(conversation, userId))
                .thenReturn(true);
        when(recordRequestRepository.existsPendingOrApprovedByRequester(conversation, userId))
                .thenReturn(true);

        // When/Then
        assertThrows(ConversationException.class,
                () -> conversationService.requestRecord(conversationId, userId));
    }

    @Test
    void approveRecord_allApproved_disablesRetention() {
        // Given
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(userId)
                .retentionPolicy(RetentionPolicy.timeBased(30))
                .recordStatus(Conversation.RecordStatus.REQUESTED)
                .build();

        UUID requesterId = UUID.randomUUID();
        UUID approverId = UUID.randomUUID();
        UUID requestId = UUID.randomUUID();

        Membership requesterMembership = Membership.builder()
                .conversation(conversation)
                .userId(requesterId)
                .role(Membership.Role.MEMBER)
                .build();

        Membership approverMembership = Membership.builder()
                .conversation(conversation)
                .userId(approverId)
                .role(Membership.Role.MEMBER)
                .build();

        conversation.getMemberships().add(requesterMembership);
        conversation.getMemberships().add(approverMembership);

        RecordRequest request = RecordRequest.builder()
                .id(requestId)
                .conversation(conversation)
                .requesterId(requesterId)
                .status(RecordRequest.Status.REQUESTED)
                .build();

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));
        when(membershipRepository.isParticipant(conversation, approverId))
                .thenReturn(true);
        when(recordRequestRepository.findById(requestId))
                .thenReturn(Optional.of(request));
        when(recordRequestRepository.countApprovedByConversation(conversation))
                .thenReturn(1L);
        when(recordRequestRepository.countOtherParticipants(conversation, requesterId))
                .thenReturn(1L);
        when(recordRequestRepository.save(any(RecordRequest.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(conversationRepository.save(any(Conversation.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // When
        conversationService.approveRecord(conversationId, requestId, approverId);

        // Then
        assertEquals(Conversation.RecordStatus.APPROVED, conversation.getRecordStatus());
        assertEquals(RecordRequest.Status.APPROVED, request.getStatus());
        verify(eventPublisher).publishRecordApproved(any(ConversationEvents.ConversationRecordApprovedV1.class));
    }

    @Test
    void createGroup_duplicateParticipants_throwsException() {
        // Given
        when(configRepository.findByKey("default_participant_limit"))
                .thenReturn(Optional.of(new ConversationConfig("default_participant_limit", "20")));

        UUID duplicateId = UUID.randomUUID();
        List<UUID> participants = List.of(duplicateId, duplicateId, UUID.randomUUID());

        // When/Then
        assertThrows(ConversationException.class,
                () -> conversationService.createGroup(userId, participants, "Test", "Desc"));
    }

    @Test
    void getConversationForParticipant_notFound_throwsException() {
        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.empty());

        assertThrows(ConversationException.class,
                () -> conversationService.getConversationForParticipant(conversationId, userId));
    }

    @Test
    void getConversationForParticipant_notParticipant_throwsException() {
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(UUID.randomUUID())
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));

        assertThrows(ConversationException.class,
                () -> conversationService.getConversationForParticipant(conversationId, userId));
    }

    @Test
    void getConversationForParticipant_validParticipant_returnsConversation() {
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(userId)
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        Membership membership = Membership.builder()
                .conversation(conversation)
                .userId(userId)
                .role(Membership.Role.MEMBER)
                .build();

        conversation.getMemberships().add(membership);

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));

        Conversation result = conversationService.getConversationForParticipant(conversationId, userId);

        assertEquals(conversation, result);
    }

    @Test
    void listConversations_defaultParams_returnsPage() {
        // Given
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(userId)
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .updatedAt(OffsetDateTime.now())
                .build();

        Membership membership = Membership.builder()
                .conversation(conversation)
                .userId(userId)
                .role(Membership.Role.MEMBER)
                .build();

        conversation.getMemberships().add(membership);

        Pageable pageable = PageRequest.of(0, 21, Sort.by(Sort.Direction.DESC, "updatedAt"));
        // Absent cursors are passed as wide sentinels (never null) so SQL params stay typed
        when(conversationRepository.findByParticipantUserIdWithCursor(
                eq(userId), any(OffsetDateTime.class), any(OffsetDateTime.class), eq(pageable)))
                .thenReturn(List.of(conversation));

        // When
        var response = conversationService.listConversations(userId, null, null, null);

        // Then
        assertNotNull(response);
        assertEquals(1, response.getConversations().size());
        assertFalse(response.isHasMore());
        assertNull(response.getNextCursor());
    }

    @Test
    void listConversations_withCursors_returnsPage() {
        // Given
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(userId)
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .updatedAt(OffsetDateTime.now())
                .build();

        Membership membership = Membership.builder()
                .conversation(conversation)
                .userId(userId)
                .role(Membership.Role.MEMBER)
                .build();

        conversation.getMemberships().add(membership);

        String before = OffsetDateTime.now().plusDays(1).toString();
        String after = OffsetDateTime.now().minusDays(1).toString();
        Pageable pageable = PageRequest.of(0, 21, Sort.by(Sort.Direction.DESC, "updatedAt"));

        when(conversationRepository.findByParticipantUserIdWithCursor(
                eq(userId), any(OffsetDateTime.class), any(OffsetDateTime.class), eq(pageable)))
                .thenReturn(List.of(conversation));

        // When
        var response = conversationService.listConversations(userId, before, after, null);

        // Then
        assertNotNull(response);
        assertEquals(1, response.getConversations().size());
    }

    @Test
    void listConversations_hasMore_returnsTruncatedPage() {
        // Given
        Conversation conversation1 = Conversation.builder()
                .id(UUID.randomUUID())
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(userId)
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .updatedAt(OffsetDateTime.now().minusMinutes(1))
                .build();

        Conversation conversation2 = Conversation.builder()
                .id(UUID.randomUUID())
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(userId)
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .updatedAt(OffsetDateTime.now())
                .build();

        Membership membership1 = Membership.builder()
                .conversation(conversation1)
                .userId(userId)
                .role(Membership.Role.MEMBER)
                .build();
        Membership membership2 = Membership.builder()
                .conversation(conversation2)
                .userId(userId)
                .role(Membership.Role.MEMBER)
                .build();
        conversation1.getMemberships().add(membership1);
        conversation2.getMemberships().add(membership2);

        // Use lenient stubbing to avoid StackOverflow from Pageable matching;
        // absent cursors arrive as wide sentinels rather than nulls
        lenient().when(conversationRepository.findByParticipantUserIdWithCursor(
                eq(userId), any(OffsetDateTime.class), any(OffsetDateTime.class), any(Pageable.class)))
                .thenReturn(List.of(conversation1, conversation2));

        // When
        var response = conversationService.listConversations(userId, null, null, 1);

        // Then
        assertNotNull(response);
        assertEquals(1, response.getConversations().size());
        assertTrue(response.isHasMore());
        assertNotNull(response.getNextCursor());
    }

    @Test
    void updateConversation_updateName_groupNonAdmin_throwsException() {
        // Given
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(UUID.randomUUID())
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        Membership membership = Membership.builder()
                .conversation(conversation)
                .userId(userId)
                .role(Membership.Role.MEMBER)
                .build();

        conversation.getMemberships().add(membership);

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));

        var request = ConversationDtos.UpdateConversationRequest.builder()
                .name("New Name")
                .build();

        // When/Then
        assertThrows(ConversationException.class,
                () -> conversationService.updateConversation(conversationId, userId, request));
    }

    @Test
    void updateConversation_updateName_oneToOne_updates() {
        // Given
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.ONE_TO_ONE)
                .participantLimit(20)
                .createdBy(userId)
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        Membership membership = Membership.builder()
                .conversation(conversation)
                .userId(userId)
                .role(Membership.Role.MEMBER)
                .build();

        conversation.getMemberships().add(membership);

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));
        when(conversationRepository.save(any(Conversation.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        var request = ConversationDtos.UpdateConversationRequest.builder()
                .name("New Name")
                .build();

        // When
        Conversation result = conversationService.updateConversation(conversationId, userId, request);

        // Then
        assertEquals("New Name", result.getName());
        verify(eventPublisher).publishConversationUpdated(any(ConversationEvents.ConversationUpdatedV1.class));
    }

    @Test
    void updateConversation_updateDescription_updates() {
        // Given
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(userId)
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        Membership membership = Membership.builder()
                .conversation(conversation)
                .userId(userId)
                .role(Membership.Role.ADMIN)
                .build();

        conversation.getMemberships().add(membership);

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));
        when(conversationRepository.save(any(Conversation.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        var request = ConversationDtos.UpdateConversationRequest.builder()
                .description("New Description")
                .build();

        // When
        Conversation result = conversationService.updateConversation(conversationId, userId, request);

        // Then
        assertEquals("New Description", result.getDescription());
        verify(eventPublisher).publishConversationUpdated(any(ConversationEvents.ConversationUpdatedV1.class));
    }

    @Test
    void updateConversation_noChanges_noEvent() {
        // Given
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(userId)
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        Membership membership = Membership.builder()
                .conversation(conversation)
                .userId(userId)
                .role(Membership.Role.ADMIN)
                .build();

        conversation.getMemberships().add(membership);

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));
        when(conversationRepository.save(any(Conversation.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        var request = ConversationDtos.UpdateConversationRequest.builder()
                .name(conversation.getName())
                .description(conversation.getDescription())
                .build();

        // When
        Conversation result = conversationService.updateConversation(conversationId, userId, request);

        // Then
        assertEquals(conversation, result);
        verify(eventPublisher, never()).publishConversationUpdated(any());
        verify(eventPublisher, never()).publishRetentionUpdated(any());
    }

    @Test
    void addParticipant_oneToOne_throwsException() {
        // Given
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.ONE_TO_ONE)
                .participantLimit(20)
                .createdBy(userId)
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        Membership membership = Membership.builder()
                .conversation(conversation)
                .userId(userId)
                .role(Membership.Role.MEMBER)
                .build();

        conversation.getMemberships().add(membership);

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));

        UUID newParticipantId = UUID.randomUUID();

        // When/Then
        assertThrows(ConversationException.class,
                () -> conversationService.addParticipant(conversationId, userId, newParticipantId));
    }

    @Test
    void addParticipant_notAdmin_throwsException() {
        // Given
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(UUID.randomUUID())
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        Membership membership = Membership.builder()
                .conversation(conversation)
                .userId(userId)
                .role(Membership.Role.MEMBER)
                .build();

        conversation.getMemberships().add(membership);

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));

        UUID newParticipantId = UUID.randomUUID();

        // When/Then
        assertThrows(ConversationException.class,
                () -> conversationService.addParticipant(conversationId, userId, newParticipantId));
    }

    @Test
    void addParticipant_blocked_throwsException() {
        // Given
        UUID newParticipantId = UUID.randomUUID();
        when(configRepository.findByKey("default_participant_limit"))
                .thenReturn(Optional.of(new ConversationConfig("default_participant_limit", "20")));

        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(userId)
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        Membership adminMembership = Membership.builder()
                .conversation(conversation)
                .userId(userId)
                .role(Membership.Role.ADMIN)
                .build();

        conversation.getMemberships().add(adminMembership);

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));
        when(membershipRepository.countByConversation(conversation))
                .thenReturn(2L);
        when(userServiceClient.checkBlock(newParticipantId, userId))
                .thenReturn(org.springframework.http.ResponseEntity.ok(
                        new UserServiceClient.BlockCheckResponse(true)));

        // When/Then
        assertThrows(ConversationException.class,
                () -> conversationService.addParticipant(conversationId, userId, newParticipantId));
    }

    @Test
    void addParticipant_success_addsMember() {
        // Given
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(userId)
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        Membership adminMembership = Membership.builder()
                .conversation(conversation)
                .userId(userId)
                .role(Membership.Role.ADMIN)
                .build();

        conversation.getMemberships().add(adminMembership);

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));
        when(membershipRepository.countByConversation(conversation))
                .thenReturn(2L);
        when(userServiceClient.checkBlock(any(), any()))
                .thenReturn(org.springframework.http.ResponseEntity.ok(
                        new UserServiceClient.BlockCheckResponse(false)));
        when(membershipRepository.save(any(Membership.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(conversationRepository.save(any(Conversation.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        UUID newParticipantId = UUID.randomUUID();

        // When
        conversationService.addParticipant(conversationId, userId, newParticipantId);

        // Then
        verify(membershipRepository).save(any(Membership.class));
        verify(eventPublisher).publishParticipantAdded(any(ConversationEvents.ParticipantAddedV1.class));
    }

    @Test
    void leaveConversation_notParticipant_throwsException() {
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(UUID.randomUUID())
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));

        assertThrows(ConversationException.class,
                () -> conversationService.leaveConversation(conversationId, userId));
    }

    @Test
    void leaveConversation_lastMember_removesMembership() {
        // Given
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(userId)
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        Membership membership = Membership.builder()
                .conversation(conversation)
                .userId(userId)
                .role(Membership.Role.ADMIN)
                .joinedAt(OffsetDateTime.now().minusDays(1))
                .build();

        conversation.getMemberships().add(membership);

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));
        when(membershipRepository.findByConversationAndRole(conversation, Membership.Role.ADMIN))
                .thenReturn(List.of());
        when(membershipRepository.findOldestMembersExcluding(conversation, userId))
                .thenReturn(List.of());
        // deleteByConversationAndUserId is void - no stub needed
        when(conversationRepository.save(any(Conversation.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // When
        conversationService.leaveConversation(conversationId, userId);

        // Then
        verify(membershipRepository).deleteByConversationAndUserId(conversation, userId);
        verify(eventPublisher).publishParticipantLeft(any(ConversationEvents.ParticipantLeftV1.class));
        verify(eventPublisher).publishConversationUpdated(any(ConversationEvents.ConversationUpdatedV1.class));
    }

    @Test
    void requestRecord_notParticipant_throwsException() {
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(UUID.randomUUID())
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));
        when(membershipRepository.isParticipant(conversation, userId))
                .thenReturn(false);

        assertThrows(ConversationException.class,
                () -> conversationService.requestRecord(conversationId, userId));
    }

    @Test
    void requestRecord_success_createsRequest() {
        // Given
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(UUID.randomUUID())
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        Membership membership = Membership.builder()
                .conversation(conversation)
                .userId(userId)
                .role(Membership.Role.MEMBER)
                .build();

        conversation.getMemberships().add(membership);

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));
        when(membershipRepository.isParticipant(conversation, userId))
                .thenReturn(true);
        when(recordRequestRepository.existsPendingOrApprovedByRequester(conversation, userId))
                .thenReturn(false);
        when(recordRequestRepository.save(any(RecordRequest.class)))
                .thenAnswer(invocation -> {
                    RecordRequest r = invocation.getArgument(0);
                    r.setId(UUID.randomUUID());
                    return r;
                });
        when(conversationRepository.save(any(Conversation.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // When
        RecordRequest result = conversationService.requestRecord(conversationId, userId);

        // Then
        assertNotNull(result);
        assertEquals(RecordRequest.Status.REQUESTED, result.getStatus());
        assertEquals(userId, result.getRequesterId());
        assertEquals(Conversation.RecordStatus.REQUESTED, conversation.getRecordStatus());
        verify(eventPublisher).publishRecordRequested(any(ConversationEvents.ConversationRecordRequestedV1.class));
    }

    @Test
    void approveRecord_notParticipant_throwsException() {
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(UUID.randomUUID())
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        UUID requestId = UUID.randomUUID();
        UUID approverId = UUID.randomUUID();

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));
        when(membershipRepository.isParticipant(conversation, approverId))
                .thenReturn(false);

        assertThrows(ConversationException.class,
                () -> conversationService.approveRecord(conversationId, requestId, approverId));
    }

    @Test
    void approveRecord_requesterCannotApprove_throwsException() {
        // Given
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(UUID.randomUUID())
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        UUID requesterId = UUID.randomUUID();
        UUID requestId = UUID.randomUUID();

        Membership membership = Membership.builder()
                .conversation(conversation)
                .userId(requesterId)
                .role(Membership.Role.MEMBER)
                .build();

        conversation.getMemberships().add(membership);

        RecordRequest request = RecordRequest.builder()
                .id(requestId)
                .conversation(conversation)
                .requesterId(requesterId)
                .status(RecordRequest.Status.REQUESTED)
                .build();

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));
        when(membershipRepository.isParticipant(conversation, requesterId))
                .thenReturn(true);
        when(recordRequestRepository.findById(requestId))
                .thenReturn(Optional.of(request));

        // When/Then
        assertThrows(ConversationException.class,
                () -> conversationService.approveRecord(conversationId, requestId, requesterId));
    }

    @Test
    void approveRecord_notRequestedStatus_throwsException() {
        // Given
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(UUID.randomUUID())
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        UUID requesterId = UUID.randomUUID();
        UUID approverId = UUID.randomUUID();
        UUID requestId = UUID.randomUUID();

        Membership requesterMembership = Membership.builder()
                .conversation(conversation)
                .userId(requesterId)
                .role(Membership.Role.MEMBER)
                .build();

        Membership approverMembership = Membership.builder()
                .conversation(conversation)
                .userId(approverId)
                .role(Membership.Role.MEMBER)
                .build();

        conversation.getMemberships().add(requesterMembership);
        conversation.getMemberships().add(approverMembership);

        RecordRequest request = RecordRequest.builder()
                .id(requestId)
                .conversation(conversation)
                .requesterId(requesterId)
                .status(RecordRequest.Status.APPROVED)
                .build();

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));
        when(membershipRepository.isParticipant(conversation, approverId))
                .thenReturn(true);
        when(recordRequestRepository.findById(requestId))
                .thenReturn(Optional.of(request));

        // When/Then
        assertThrows(ConversationException.class,
                () -> conversationService.approveRecord(conversationId, requestId, approverId));
    }

    @Test
    void approveRecord_notAllApproved_noRetentionChange() {
        // Given
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(UUID.randomUUID())
                .retentionPolicy(RetentionPolicy.timeBased(30))
                .recordStatus(Conversation.RecordStatus.REQUESTED)
                .build();

        UUID requesterId = UUID.randomUUID();
        UUID approverId = UUID.randomUUID();
        UUID requestId = UUID.randomUUID();

        Membership requesterMembership = Membership.builder()
                .conversation(conversation)
                .userId(requesterId)
                .role(Membership.Role.MEMBER)
                .build();

        Membership approverMembership = Membership.builder()
                .conversation(conversation)
                .userId(approverId)
                .role(Membership.Role.MEMBER)
                .build();

        conversation.getMemberships().add(requesterMembership);
        conversation.getMemberships().add(approverMembership);

        RecordRequest request = RecordRequest.builder()
                .id(requestId)
                .conversation(conversation)
                .requesterId(requesterId)
                .status(RecordRequest.Status.REQUESTED)
                .build();

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));
        when(membershipRepository.isParticipant(conversation, approverId))
                .thenReturn(true);
        when(recordRequestRepository.findById(requestId))
                .thenReturn(Optional.of(request));
        when(recordRequestRepository.countApprovedByConversation(conversation))
                .thenReturn(0L);
        when(recordRequestRepository.countOtherParticipants(conversation, requesterId))
                .thenReturn(2L);
        when(recordRequestRepository.save(any(RecordRequest.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // When
        conversationService.approveRecord(conversationId, requestId, approverId);

        // Then
        assertEquals(RecordRequest.Status.APPROVED, request.getStatus());
        assertEquals(Conversation.RecordStatus.REQUESTED, conversation.getRecordStatus());
        verify(eventPublisher).publishRecordApproved(any(ConversationEvents.ConversationRecordApprovedV1.class));
        verify(eventPublisher, never()).publishRetentionUpdated(any());
    }

    @Test
    void declineRecord_notParticipant_throwsException() {
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(UUID.randomUUID())
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        UUID requestId = UUID.randomUUID();
        UUID declinerId = UUID.randomUUID();

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));
        when(membershipRepository.isParticipant(conversation, declinerId))
                .thenReturn(false);

        assertThrows(ConversationException.class,
                () -> conversationService.declineRecord(conversationId, requestId, declinerId));
    }

    @Test
    void declineRecord_requesterCannotDecline_throwsException() {
        // Given
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(UUID.randomUUID())
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        UUID requesterId = UUID.randomUUID();
        UUID requestId = UUID.randomUUID();

        Membership membership = Membership.builder()
                .conversation(conversation)
                .userId(requesterId)
                .role(Membership.Role.MEMBER)
                .build();

        conversation.getMemberships().add(membership);

        RecordRequest request = RecordRequest.builder()
                .id(requestId)
                .conversation(conversation)
                .requesterId(requesterId)
                .status(RecordRequest.Status.REQUESTED)
                .build();

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));
        when(membershipRepository.isParticipant(conversation, requesterId))
                .thenReturn(true);
        when(recordRequestRepository.findById(requestId))
                .thenReturn(Optional.of(request));

        // When/Then
        assertThrows(ConversationException.class,
                () -> conversationService.declineRecord(conversationId, requestId, requesterId));
    }

    @Test
    void declineRecord_notRequestedStatus_throwsException() {
        // Given
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(UUID.randomUUID())
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        UUID requesterId = UUID.randomUUID();
        UUID declinerId = UUID.randomUUID();
        UUID requestId = UUID.randomUUID();

        Membership requesterMembership = Membership.builder()
                .conversation(conversation)
                .userId(requesterId)
                .role(Membership.Role.MEMBER)
                .build();

        Membership declinerMembership = Membership.builder()
                .conversation(conversation)
                .userId(declinerId)
                .role(Membership.Role.MEMBER)
                .build();

        conversation.getMemberships().add(requesterMembership);
        conversation.getMemberships().add(declinerMembership);

        RecordRequest request = RecordRequest.builder()
                .id(requestId)
                .conversation(conversation)
                .requesterId(requesterId)
                .status(RecordRequest.Status.APPROVED)
                .build();

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));
        when(membershipRepository.isParticipant(conversation, declinerId))
                .thenReturn(true);
        when(recordRequestRepository.findById(requestId))
                .thenReturn(Optional.of(request));

        // When/Then
        assertThrows(ConversationException.class,
                () -> conversationService.declineRecord(conversationId, requestId, declinerId));
    }

    @Test
    void declineRecord_success_declinesRequest() {
        // Given
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(UUID.randomUUID())
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.REQUESTED)
                .build();

        UUID requesterId = UUID.randomUUID();
        UUID declinerId = UUID.randomUUID();
        UUID requestId = UUID.randomUUID();

        Membership requesterMembership = Membership.builder()
                .conversation(conversation)
                .userId(requesterId)
                .role(Membership.Role.MEMBER)
                .build();

        Membership declinerMembership = Membership.builder()
                .conversation(conversation)
                .userId(declinerId)
                .role(Membership.Role.MEMBER)
                .build();

        conversation.getMemberships().add(requesterMembership);
        conversation.getMemberships().add(declinerMembership);

        RecordRequest request = RecordRequest.builder()
                .id(requestId)
                .conversation(conversation)
                .requesterId(requesterId)
                .status(RecordRequest.Status.REQUESTED)
                .build();

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));
        when(membershipRepository.isParticipant(conversation, declinerId))
                .thenReturn(true);
        when(recordRequestRepository.findById(requestId))
                .thenReturn(Optional.of(request));
        when(recordRequestRepository.save(any(RecordRequest.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // When
        conversationService.declineRecord(conversationId, requestId, declinerId);

        // Then
        assertEquals(RecordRequest.Status.DECLINED, request.getStatus());
        verify(eventPublisher).publishRecordDeclined(any(ConversationEvents.ConversationRecordDeclinedV1.class));
    }

    @Test
    void revokeRecord_notParticipant_throwsException() {
        // Given
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(UUID.randomUUID())
                .retentionPolicy(RetentionPolicy.defaultPolicy())
                .recordStatus(Conversation.RecordStatus.NONE)
                .build();

        Membership membership = Membership.builder()
                .conversation(conversation)
                .userId(userId)
                .role(Membership.Role.MEMBER)
                .build();

        conversation.getMemberships().add(membership);

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));
        when(membershipRepository.isParticipant(conversation, userId))
                .thenReturn(false);

        // When/Then
        assertThrows(ConversationException.class,
                () -> conversationService.revokeRecord(conversationId, userId));
    }

    @Test
    void revokeRecord_success_revokesRetention() {
        // Given
        Conversation conversation = Conversation.builder()
                .id(conversationId)
                .type(Conversation.ConversationType.GROUP)
                .participantLimit(20)
                .createdBy(userId)
                .retentionPolicy(RetentionPolicy.timeBased(30))
                .recordStatus(Conversation.RecordStatus.APPROVED)
                .build();

        Membership membership = Membership.builder()
                .conversation(conversation)
                .userId(userId)
                .role(Membership.Role.ADMIN)
                .build();

        conversation.getMemberships().add(membership);

        when(conversationRepository.findWithMembershipsById(conversationId))
                .thenReturn(Optional.of(conversation));
        when(membershipRepository.isParticipant(conversation, userId))
                .thenReturn(true);
        // revokeOpenRequests is void - no stub needed
        when(conversationRepository.save(any(Conversation.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // When
        conversationService.revokeRecord(conversationId, userId);

        // Then
        assertEquals(Conversation.RecordStatus.REVOKED, conversation.getRecordStatus());
        // Retention policy is NOT reset by revokeRecord (only record status changes)
        assertEquals(RetentionPolicy.timeBased(30), conversation.getRetentionPolicy());
        verify(eventPublisher).publishRecordRevoked(any(ConversationEvents.ConversationRecordRevokedV1.class));
    }
}
