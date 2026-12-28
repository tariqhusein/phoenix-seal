package io.phoenixseal.conversation.service;

import io.phoenixseal.conversation.client.UserServiceClient;
import io.phoenixseal.conversation.entity.Conversation;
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
import io.phoenixseal.conversation.web.ConversationDtos;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Service for conversation business logic. */
@Service
@Transactional
public class ConversationService {

  private static final Logger log = LoggerFactory.getLogger(ConversationService.class);
  private static final int DEFAULT_PAGE_SIZE = 20;
  private static final int MAX_PAGE_SIZE = 100;
  /** Safe cursor sentinels inside Postgres's timestamptz range (4713 BC - 294276 AD). */
  private static final OffsetDateTime EPOCH_START =
      OffsetDateTime.of(1970, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
  private static final OffsetDateTime EPOCH_END =
      OffsetDateTime.of(9999, 12, 31, 23, 59, 59, 0, ZoneOffset.UTC);

  private final ConversationRepository conversationRepository;
  private final MembershipRepository membershipRepository;
  private final RecordRequestRepository recordRequestRepository;
  private final ConversationConfigRepository configRepository;
  private final UserServiceClient userServiceClient;
  private final EventPublisher eventPublisher;

  public ConversationService(
      ConversationRepository conversationRepository,
      MembershipRepository membershipRepository,
      RecordRequestRepository recordRequestRepository,
      ConversationConfigRepository configRepository,
      UserServiceClient userServiceClient,
      EventPublisher eventPublisher) {
    this.conversationRepository = conversationRepository;
    this.membershipRepository = membershipRepository;
    this.recordRequestRepository = recordRequestRepository;
    this.configRepository = configRepository;
    this.userServiceClient = userServiceClient;
    this.eventPublisher = eventPublisher;
  }

  /** Create a 1:1 conversation. */
  public Conversation createOneToOne(UUID creatorId, UUID participantId) {
    // Validate not creating with self
    if (creatorId.equals(participantId)) {
      throw ConversationException.cannotCreateWithSelf();
    }

    // Check contact status
    var contactStatus = checkContactStatus(creatorId, participantId);
    if ("PENDING".equals(contactStatus.status()) && contactStatus.mutualApproval()) {
      throw ConversationException.contactPendingApproval();
    }

    // Check blocks (both directions)
    checkBlock(creatorId, participantId);
    checkBlock(participantId, creatorId);

    // Create conversation
    Conversation conversation =
        Conversation.builder()
            .type(Conversation.ConversationType.ONE_TO_ONE)
            .participantLimit(getDefaultParticipantLimit())
            .createdBy(creatorId)
            .build();

    conversation = conversationRepository.save(conversation);

    // Create memberships (both MEMBER for 1:1)
    Membership creatorMembership =
        Membership.builder()
            .conversation(conversation)
            .userId(creatorId)
            .role(Membership.Role.MEMBER)
            .build();

    Membership participantMembership =
        Membership.builder()
            .conversation(conversation)
            .userId(participantId)
            .role(Membership.Role.MEMBER)
            .build();

    List<Membership> memberships = new ArrayList<>();
    memberships.add(creatorMembership);
    memberships.add(participantMembership);
    conversation.getMemberships().addAll(memberships);
    membershipRepository.save(creatorMembership);
    membershipRepository.save(participantMembership);

    // Emit event
    publishConversationCreated(conversation, List.of(creatorMembership, participantMembership));

    log.info(
        "Created 1:1 conversation {} between {} and {}",
        conversation.getId(),
        creatorId,
        participantId);
    return conversation;
  }

  /** Create a group conversation. */
  public Conversation createGroup(
      UUID creatorId, List<UUID> participantIds, String name, String description) {
    // The creator is added as a member automatically, so the listed
    // participants plus the creator must form a group of at least 2.
    if (participantIds.isEmpty()) {
      throw ConversationException.invalidParticipantCountGroup();
    }

    int limit = getDefaultParticipantLimit();
    if (participantIds.size() + 1 > limit) {
      throw ConversationException.participantLimitExceeded(limit);
    }

    // Check for duplicates and self
    if (participantIds.contains(creatorId)) {
      throw ConversationException.cannotCreateWithSelf();
    }
    if (participantIds.size() != participantIds.stream().distinct().count()) {
      throw ConversationException.invalidArgument("Duplicate participants not allowed");
    }

    // Check blocks (creator -> each participant)
    for (UUID participantId : participantIds) {
      checkBlock(participantId, creatorId);
    }

    // Create conversation
    Conversation conversation =
        Conversation.builder()
            .type(Conversation.ConversationType.GROUP)
            .name(name)
            .description(description)
            .participantLimit(limit)
            .createdBy(creatorId)
            .build();

    conversation = conversationRepository.save(conversation);

    // Create memberships (creator = ADMIN, others = MEMBER)
    Membership creatorMembership =
        Membership.builder()
            .conversation(conversation)
            .userId(creatorId)
            .role(Membership.Role.ADMIN)
            .build();

    membershipRepository.save(creatorMembership);

    List<Membership> memberships = new ArrayList<>();
    memberships.add(creatorMembership);

    for (UUID participantId : participantIds) {
      Membership membership =
          Membership.builder()
              .conversation(conversation)
              .userId(participantId)
              .role(Membership.Role.MEMBER)
              .build();
      memberships.add(membership);
      membershipRepository.save(membership);
    }
    conversation.getMemberships().addAll(memberships);

    // Emit event
    publishConversationCreated(conversation, memberships);

    log.info(
        "Created group conversation {} by {} with {} participants",
        conversation.getId(),
        creatorId,
        participantIds.size());
    return conversation;
  }

  /** Get conversation details for a participant. */
  @Transactional(readOnly = true)
  public Conversation getConversationForParticipant(UUID conversationId, UUID userId) {
    Conversation conversation =
        conversationRepository
            .findWithMembershipsById(conversationId)
            .orElseThrow(() -> ConversationException.notFound(conversationId.toString()));

    // Verify membership
    boolean isParticipant =
        conversation.getMemberships().stream().anyMatch(m -> m.getUserId().equals(userId));

    if (!isParticipant) {
      throw ConversationException.notParticipant();
    }

    return conversation;
  }

  /** List conversations for a user with cursor-based pagination. */
  @Transactional(readOnly = true)
  public ConversationDtos.ConversationPageResponse listConversations(
      UUID userId, String beforeSeq, String afterSeq, Integer limit) {

    int pageSize = Math.min(limit != null ? limit : DEFAULT_PAGE_SIZE, MAX_PAGE_SIZE);
    // Cursor bounds are never passed as null to the repository query; Postgres cannot
    // type a null parameter, and OffsetDateTime.MIN/MAX exceed its timestamp range,
    // so use safe epoch-based sentinels covering all real conversation timestamps.
    OffsetDateTime before =
        beforeSeq != null ? OffsetDateTime.parse(beforeSeq) : EPOCH_START;
    OffsetDateTime after =
        afterSeq != null ? OffsetDateTime.parse(afterSeq) : EPOCH_END;

    Pageable pageable = PageRequest.of(0, pageSize + 1, Sort.by(Sort.Direction.DESC, "updatedAt"));

    List<Conversation> conversations =
        conversationRepository.findByParticipantUserIdWithCursor(userId, after, before, pageable);

    boolean hasMore = conversations.size() > pageSize;
    if (hasMore) {
      conversations = conversations.subList(0, pageSize);
    }

    String nextCursor =
        hasMore && !conversations.isEmpty()
            ? conversations.get(conversations.size() - 1).getUpdatedAt().toString()
            : null;

    List<ConversationDtos.ConversationListItem> items =
        conversations.stream()
            .map(c -> toConversationListItem(c, userId))
            .collect(Collectors.toList());

    return ConversationDtos.ConversationPageResponse.builder()
        .conversations(items)
        .hasMore(hasMore)
        .nextCursor(nextCursor)
        .build();
  }

  /** Update conversation metadata (admin only for groups). */
  public Conversation updateConversation(
      UUID conversationId, UUID userId, ConversationDtos.UpdateConversationRequest request) {
    Conversation conversation =
        conversationRepository
            .findWithMembershipsById(conversationId)
            .orElseThrow(() -> ConversationException.notFound(conversationId.toString()));

    // Check authorization
    Membership membership =
        conversation.getMemberships().stream()
            .filter(m -> m.getUserId().equals(userId))
            .findFirst()
            .orElseThrow(ConversationException::notParticipant);

    boolean isAdmin = membership.getRole() == Membership.Role.ADMIN;
    boolean isOneToOne = conversation.getType() == Conversation.ConversationType.ONE_TO_ONE;

    if (!isAdmin && !isOneToOne) {
      throw ConversationException.notAdmin();
    }

    // Track changes for event
    List<String> changedFields = new ArrayList<>();

    if (request.getName() != null && !request.getName().equals(conversation.getName())) {
      conversation.setName(request.getName());
      changedFields.add("name");
    }

    if (request.getDescription() != null
        && !request.getDescription().equals(conversation.getDescription())) {
      conversation.setDescription(request.getDescription());
      changedFields.add("description");
    }

    boolean retentionChanged = false;
    if (request.getRetentionPolicy() != null) {
      RetentionPolicy newPolicy = request.getRetentionPolicy();
      if (!newPolicy.equals(conversation.getRetentionPolicy())) {
        validateRetentionPolicy(newPolicy);
        conversation.setRetentionPolicy(newPolicy);
        changedFields.add("retentionPolicy");
        retentionChanged = true;
      }
    }

    conversation = conversationRepository.save(conversation);

    // Emit appropriate event
    if (retentionChanged) {
      publishRetentionUpdated(conversation);
    } else if (!changedFields.isEmpty()) {
      publishConversationUpdated(conversation, changedFields);
    }

    return conversation;
  }

  /** Add participant to conversation. */
  public Membership addParticipant(UUID conversationId, UUID adminId, UUID newParticipantId) {
    Conversation conversation =
        conversationRepository
            .findWithMembershipsById(conversationId)
            .orElseThrow(() -> ConversationException.notFound(conversationId.toString()));

    // Check admin authorization
    Membership adminMembership =
        conversation.getMemberships().stream()
            .filter(m -> m.getUserId().equals(adminId))
            .findFirst()
            .orElseThrow(ConversationException::notParticipant);

    boolean isAdmin = adminMembership.getRole() == Membership.Role.ADMIN;
    boolean isOneToOne = conversation.getType() == Conversation.ConversationType.ONE_TO_ONE;

    if (!isAdmin && !isOneToOne) {
      throw ConversationException.notAdmin();
    }

    // Check participant limit
    long currentCount = membershipRepository.countByConversation(conversation);
    if (currentCount >= conversation.getParticipantLimit()) {
      throw ConversationException.participantLimitExceeded(conversation.getParticipantLimit());
    }

    // Check if already a participant
    if (conversation.getMemberships().stream()
        .anyMatch(m -> m.getUserId().equals(newParticipantId))) {
      throw ConversationException.invalidArgument("User is already a participant");
    }

    // Check block (new participant blocked admin?)
    checkBlock(newParticipantId, adminId);

    // Add membership
    Membership membership =
        Membership.builder()
            .conversation(conversation)
            .userId(newParticipantId)
            .role(Membership.Role.MEMBER)
            .build();

    membership = membershipRepository.save(membership);
    // Keep the in-memory collection in sync: addParticipant is followed by a
    // re-read in the same request, which returns the managed Conversation from
    // the persistence context and would otherwise omit the new member.
    conversation.getMemberships().add(membership);

    // Update conversation updatedAt
    conversation.setUpdatedAt(OffsetDateTime.now());
    conversationRepository.save(conversation);

    // Emit events
    publishConversationUpdated(conversation, List.of("participants"));
    publishParticipantAdded(conversation.getId(), newParticipantId, "MEMBER");

    return membership;
  }

  /** Remove participant from conversation (admin only). */
  public void removeParticipant(UUID conversationId, UUID adminId, UUID targetUserId) {
    Conversation conversation =
        conversationRepository
            .findWithMembershipsById(conversationId)
            .orElseThrow(() -> ConversationException.notFound(conversationId.toString()));

    // Check admin authorization
    Membership adminMembership =
        conversation.getMemberships().stream()
            .filter(m -> m.getUserId().equals(adminId))
            .findFirst()
            .orElseThrow(ConversationException::notParticipant);

    if (adminMembership.getRole() != Membership.Role.ADMIN) {
      throw ConversationException.notAdmin();
    }

    // Cannot remove self
    if (adminId.equals(targetUserId)) {
      throw ConversationException.cannotRemoveSelf();
    }

    // Check target is participant
    Membership targetMembership =
        conversation.getMemberships().stream()
            .filter(m -> m.getUserId().equals(targetUserId))
            .findFirst()
            .orElseThrow(() -> invalidArgument("Target user is not a participant"));

    // Remove membership
    membershipRepository.deleteByConversationAndUserId(conversation, targetUserId);

    // Update conversation updatedAt
    conversation.setUpdatedAt(OffsetDateTime.now());
    conversationRepository.save(conversation);

    // Emit events
    publishConversationUpdated(conversation, List.of("participants"));
    publishParticipantRemoved(conversation.getId(), targetUserId);
  }

  /** Leave conversation. */
  public void leaveConversation(UUID conversationId, UUID userId) {
    Conversation conversation =
        conversationRepository
            .findWithMembershipsById(conversationId)
            .orElseThrow(() -> ConversationException.notFound(conversationId.toString()));

    // Check membership
    Membership membership =
        conversation.getMemberships().stream()
            .filter(m -> m.getUserId().equals(userId))
            .findFirst()
            .orElseThrow(ConversationException::notParticipant);

    boolean wasAdmin = membership.getRole() == Membership.Role.ADMIN;

    // Remove membership
    membershipRepository.deleteByConversationAndUserId(conversation, userId);

    // If last admin left, promote oldest remaining member
    if (wasAdmin) {
      List<Membership> remainingAdmins =
          membershipRepository.findByConversationAndRole(conversation, Membership.Role.ADMIN);
      if (remainingAdmins.isEmpty()) {
        List<Membership> members =
            membershipRepository.findOldestMembersExcluding(conversation, userId);
        if (!members.isEmpty()) {
          Membership oldest = members.get(0);
          oldest.setRole(Membership.Role.ADMIN);
          membershipRepository.save(oldest);
          log.info("Promoted {} to admin in conversation {}", oldest.getUserId(), conversationId);
        }
      }
    }

    // Update conversation updatedAt
    conversation.setUpdatedAt(OffsetDateTime.now());
    conversationRepository.save(conversation);

    // Emit events
    publishConversationUpdated(conversation, List.of("participants"));
    publishParticipantLeft(conversation.getId(), userId);
  }

  /** Request conversation record (retention exemption). */
  public RecordRequest requestRecord(UUID conversationId, UUID userId) {
    Conversation conversation =
        conversationRepository
            .findWithMembershipsById(conversationId)
            .orElseThrow(() -> ConversationException.notFound(conversationId.toString()));

    // Verify membership
    if (!membershipRepository.isParticipant(conversation, userId)) {
      throw ConversationException.notParticipant();
    }

    // Check for existing REQUESTED or APPROVED request
    if (recordRequestRepository.existsPendingOrApprovedByRequester(conversation, userId)) {
      throw ConversationException.recordAlreadyApproved();
    }

    // Create record request
    RecordRequest request =
        RecordRequest.builder()
            .conversation(conversation)
            .requesterId(userId)
            .status(RecordRequest.Status.REQUESTED)
            .build();

    request = recordRequestRepository.save(request);

    // Update conversation record status
    conversation.setRecordStatus(Conversation.RecordStatus.REQUESTED);
    conversationRepository.save(conversation);

    // Emit event
    publishRecordRequested(conversation.getId(), request.getId(), userId);

    return request;
  }

  /** Approve record request. */
  public void approveRecord(UUID conversationId, UUID requestId, UUID approverId) {
    Conversation conversation =
        conversationRepository
            .findWithMembershipsById(conversationId)
            .orElseThrow(() -> ConversationException.notFound(conversationId.toString()));

    // Verify membership and not requester
    if (!membershipRepository.isParticipant(conversation, approverId)) {
      throw ConversationException.notParticipant();
    }

    RecordRequest request =
        recordRequestRepository
            .findById(requestId)
            .orElseThrow(ConversationException::recordRequestNotFound);

    if (request.getRequesterId().equals(approverId)) {
      throw ConversationException.cannotApproveOwnRequest();
    }

    if (request.getStatus() != RecordRequest.Status.REQUESTED) {
      throw ConversationException.invalidArgument("Request is not in REQUESTED status");
    }

    // Update request status
    request.setStatus(RecordRequest.Status.APPROVED);
    request.setResolvedAt(OffsetDateTime.now());
    recordRequestRepository.save(request);

    // Check if all other participants have approved
    long approvedCount = recordRequestRepository.countApprovedByConversation(conversation);
    long otherParticipants =
        recordRequestRepository.countOtherParticipants(conversation, request.getRequesterId());

    if (approvedCount >= otherParticipants) {
      // All approved - disable retention
      conversation.setRecordStatus(Conversation.RecordStatus.APPROVED);
      conversationRepository.save(conversation);
    }

    // Emit event
    publishRecordApproved(conversation.getId(), requestId, approverId);
  }

  /** Decline record request. */
  public void declineRecord(UUID conversationId, UUID requestId, UUID declinerId) {
    Conversation conversation =
        conversationRepository
            .findWithMembershipsById(conversationId)
            .orElseThrow(() -> ConversationException.notFound(conversationId.toString()));

    // Verify membership and not requester
    if (!membershipRepository.isParticipant(conversation, declinerId)) {
      throw ConversationException.notParticipant();
    }

    RecordRequest request =
        recordRequestRepository
            .findById(requestId)
            .orElseThrow(ConversationException::recordRequestNotFound);

    if (request.getRequesterId().equals(declinerId)) {
      throw ConversationException.invalidArgument("Cannot decline your own request");
    }

    if (request.getStatus() != RecordRequest.Status.REQUESTED) {
      throw ConversationException.invalidArgument("Request is not in REQUESTED status");
    }

    // Update request status
    request.setStatus(RecordRequest.Status.DECLINED);
    request.setResolvedAt(OffsetDateTime.now());
    recordRequestRepository.save(request);

    // Emit event
    publishRecordDeclined(conversation.getId(), requestId, declinerId);
  }

  /** Revoke record (retention exemption). */
  public void revokeRecord(UUID conversationId, UUID userId) {
    Conversation conversation =
        conversationRepository
            .findWithMembershipsById(conversationId)
            .orElseThrow(() -> ConversationException.notFound(conversationId.toString()));

    // Verify membership
    if (!membershipRepository.isParticipant(conversation, userId)) {
      throw ConversationException.notParticipant();
    }

    // Update conversation record status
    conversation.setRecordStatus(Conversation.RecordStatus.REVOKED);
    conversationRepository.save(conversation);

    // Revoke open requests
    recordRequestRepository.revokeOpenRequests(conversation, OffsetDateTime.now());

    // Emit event
    publishRecordRevoked(conversation.getId(), userId);
  }

  // Private helper methods

  private int getDefaultParticipantLimit() {
    return configRepository
        .findByKey("default_participant_limit")
        .map(c -> Integer.parseInt(c.getValue()))
        .orElse(20);
  }

  private UserServiceClient.ContactStatusResponse checkContactStatus(
      UUID userId, UUID contactUserId) {
    try {
      var response = userServiceClient.getContactStatus(contactUserId, userId);
      if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
        return response.getBody();
      }
      // If contact doesn't exist, treat as NONE status
      return new UserServiceClient.ContactStatusResponse("NONE", false);
    } catch (Exception e) {
      // Log without user-controlled exception message to prevent log injection (CWE-117)
      // Convert UUIDs to strings directly to avoid taint analysis tracking UUID objects
      log.warn(
          "Failed to check contact status between {} and {}: exception type {}",
          userId.toString(),
          contactUserId.toString(),
          e.getClass().getSimpleName());
      throw ConversationException.userServiceUnavailable();
    }
  }

  private void checkBlock(UUID blockerId, UUID blockedId) {
    try {
      var response = userServiceClient.checkBlock(blockedId, blockerId);
      if (response.getStatusCode().is2xxSuccessful()
          && response.getBody() != null
          && response.getBody().blocked()) {
        // Emit blocked event
        UUID dummyConversationId = UUID.randomUUID(); // No conversation created yet
        publishCreateBlocked(dummyConversationId, blockerId, blockedId);
        throw ConversationException.blockedByRecipient();
      }
    } catch (ConversationException e) {
      throw e;
    } catch (Exception e) {
      // Log without user-controlled exception message to prevent log injection (CWE-117)
      // Convert UUIDs to strings directly to avoid taint analysis tracking UUID objects
      log.warn(
          "Failed to check block from {} to {}: exception type {}",
          blockerId.toString(),
          blockedId.toString(),
          e.getClass().getSimpleName());
      throw ConversationException.userServiceUnavailable();
    }
  }

  private void validateRetentionPolicy(RetentionPolicy policy) {
    if (policy instanceof RetentionPolicy.TimeBasedRetentionPolicy timeBased) {
      if (timeBased.getTtlDays() < 1 || timeBased.getTtlDays() > 365) {
        throw ConversationException.invalidRetentionTtl();
      }
    } else if (policy instanceof RetentionPolicy.MessageCountRetentionPolicy messageCount) {
      if (messageCount.getMaxMessages() < 100 || messageCount.getMaxMessages() > 10000) {
        throw ConversationException.invalidRetentionCount();
      }
    }
  }

  private void publishConversationCreated(Conversation conversation, List<Membership> memberships) {
    List<ConversationEvents.ConversationCreatedV1.ParticipantInfo> participants =
        memberships.stream()
            .map(
                m ->
                    ConversationEvents.ConversationCreatedV1.ParticipantInfo.builder()
                        .userId(m.getUserId())
                        .role(m.getRole().name())
                        .build())
            .collect(Collectors.toList());

    ConversationEvents.ConversationCreatedV1 payload =
        ConversationEvents.ConversationCreatedV1.builder()
            .conversationId(conversation.getId())
            .type(conversation.getType().name())
            .participants(participants)
            .createdBy(conversation.getCreatedBy())
            .retentionPolicy(conversation.getRetentionPolicy())
            .build();

    eventPublisher.publishConversationCreated(payload);
  }

  private void publishConversationUpdated(Conversation conversation, List<String> changedFields) {
    List<ConversationEvents.ConversationUpdatedV1.ParticipantInfo> participants =
        conversation.getMemberships().stream()
            .map(
                m ->
                    ConversationEvents.ConversationUpdatedV1.ParticipantInfo.builder()
                        .userId(m.getUserId())
                        .role(m.getRole().name())
                        .build())
            .collect(Collectors.toList());

    ConversationEvents.ConversationUpdatedV1 payload =
        ConversationEvents.ConversationUpdatedV1.builder()
            .conversationId(conversation.getId())
            .changedFields(changedFields)
            .participants(participants)
            .build();

    eventPublisher.publishConversationUpdated(payload);
  }

  private void publishRetentionUpdated(Conversation conversation) {
    ConversationEvents.ConversationRetentionUpdatedV1 payload =
        ConversationEvents.ConversationRetentionUpdatedV1.builder()
            .conversationId(conversation.getId())
            .retentionPolicy(conversation.getRetentionPolicy())
            .build();

    eventPublisher.publishRetentionUpdated(payload);
  }

  private void publishParticipantAdded(UUID conversationId, UUID userId, String role) {
    ConversationEvents.ParticipantAddedV1 payload =
        ConversationEvents.ParticipantAddedV1.builder()
            .conversationId(conversationId)
            .userId(userId)
            .role(role)
            .build();

    eventPublisher.publishParticipantAdded(payload);
  }

  private void publishParticipantRemoved(UUID conversationId, UUID userId) {
    ConversationEvents.ParticipantRemovedV1 payload =
        ConversationEvents.ParticipantRemovedV1.builder()
            .conversationId(conversationId)
            .userId(userId)
            .build();

    eventPublisher.publishParticipantRemoved(payload);
  }

  private void publishParticipantLeft(UUID conversationId, UUID userId) {
    ConversationEvents.ParticipantLeftV1 payload =
        ConversationEvents.ParticipantLeftV1.builder()
            .conversationId(conversationId)
            .userId(userId)
            .build();

    eventPublisher.publishParticipantLeft(payload);
  }

  private void publishRecordRequested(UUID conversationId, UUID requestId, UUID requesterId) {
    ConversationEvents.ConversationRecordRequestedV1 payload =
        ConversationEvents.ConversationRecordRequestedV1.builder()
            .conversationId(conversationId)
            .requestId(requestId)
            .requesterId(requesterId)
            .build();

    eventPublisher.publishRecordRequested(payload);
  }

  private void publishRecordApproved(UUID conversationId, UUID requestId, UUID approverId) {
    ConversationEvents.ConversationRecordApprovedV1 payload =
        ConversationEvents.ConversationRecordApprovedV1.builder()
            .conversationId(conversationId)
            .requestId(requestId)
            .approverId(approverId)
            .build();

    eventPublisher.publishRecordApproved(payload);
  }

  private void publishRecordDeclined(UUID conversationId, UUID requestId, UUID declinerId) {
    ConversationEvents.ConversationRecordDeclinedV1 payload =
        ConversationEvents.ConversationRecordDeclinedV1.builder()
            .conversationId(conversationId)
            .requestId(requestId)
            .declinerId(declinerId)
            .build();

    eventPublisher.publishRecordDeclined(payload);
  }

  private void publishRecordRevoked(UUID conversationId, UUID revokerId) {
    ConversationEvents.ConversationRecordRevokedV1 payload =
        ConversationEvents.ConversationRecordRevokedV1.builder()
            .conversationId(conversationId)
            .revokerId(revokerId)
            .build();

    eventPublisher.publishRecordRevoked(payload);
  }

  private void publishCreateBlocked(UUID conversationId, UUID blockerId, UUID blockedId) {
    ConversationEvents.ConversationCreateBlockedV1 payload =
        ConversationEvents.ConversationCreateBlockedV1.builder()
            .conversationId(conversationId)
            .blockerId(blockerId)
            .blockedId(blockedId)
            .build();

    eventPublisher.publishCreateBlocked(payload);
  }

  private ConversationDtos.ConversationListItem toConversationListItem(
      Conversation conversation, UUID currentUserId) {
    // Get participant info (excluding blocked users - would need block check)
    List<ConversationDtos.ConversationListItem.ParticipantInfo> participants =
        conversation.getMemberships().stream()
            .map(
                m ->
                    ConversationDtos.ConversationListItem.ParticipantInfo.builder()
                        .userId(m.getUserId())
                        .role(m.getRole().name())
                        .displayName("") // Would be populated from user-service
                        .avatarUrl("")
                        .build())
            .collect(Collectors.toList());

    return ConversationDtos.ConversationListItem.builder()
        .conversationId(conversation.getId())
        .type(conversation.getType().name())
        .name(conversation.getName())
        .participants(participants)
        .retentionPolicy(conversation.getRetentionPolicy())
        .recordStatus(conversation.getRecordStatus().name())
        .updatedAt(conversation.getUpdatedAt().toString())
        .lastMessagePreview(null) // Would be populated from message events
        .build();
  }

  /**
   * Gets participant user IDs for a conversation (internal use). Returns sorted list of participant
   * user IDs.
   *
   * @param conversationId the conversation ID
   * @return list of participant user IDs as strings, or null if conversation not found
   */
  @Transactional(readOnly = true)
  public List<String> getParticipantIds(UUID conversationId) {
    Conversation conversation = conversationRepository.findById(conversationId).orElse(null);
    if (conversation == null) {
      return null;
    }
    return conversation.getMemberships().stream()
        .map(m -> m.getUserId().toString())
        .sorted()
        .collect(Collectors.toList());
  }

  // Helper for invalid argument
  private ConversationException invalidArgument(String message) {
    return new ConversationException(
        "INVALID_ARGUMENT", message, org.springframework.http.HttpStatus.BAD_REQUEST);
  }
}
