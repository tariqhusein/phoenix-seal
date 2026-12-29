package io.phoenixseal.presence.service;

import io.phoenixseal.presence.client.UserServiceClient;
import io.phoenixseal.presence.model.DeviceHeartbeat;
import io.phoenixseal.presence.repository.DeviceHeartbeatRepository;
import io.phoenixseal.presence.repository.UserPresenceStateRepository;
import io.phoenixseal.presence.web.ContactsPresenceResponse;
import io.phoenixseal.presence.web.PresenceResponse;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Service for querying user presence. Handles visibility rules: only ACCEPTED contacts can see
 * presence, blocked users get 404.
 */
@Service
public class PresenceQueryService {

  private static final Logger log = LoggerFactory.getLogger(PresenceQueryService.class);

  private final UserPresenceStateRepository presenceStateRepository;
  private final DeviceHeartbeatRepository heartbeatRepository;
  private final UserServiceClient userServiceClient;

  /**
   * Creates the presence query service.
   *
   * @param presenceStateRepository repository for derived presence state
   * @param heartbeatRepository repository for device heartbeats
   * @param userServiceClient client used to check contact relationships
   */
  public PresenceQueryService(
      UserPresenceStateRepository presenceStateRepository,
      DeviceHeartbeatRepository heartbeatRepository,
      UserServiceClient userServiceClient) {
    this.presenceStateRepository = presenceStateRepository;
    this.heartbeatRepository = heartbeatRepository;
    this.userServiceClient = userServiceClient;
  }

  /**
   * Gets presence for a specific user. Visibility rules: - Self: always allowed - ACCEPTED contact:
   * allowed - PENDING, BLOCKED, NOT_FOUND: 404 (no info leak)
   *
   * @param targetUserId the user to query
   * @param requesterUserId the authenticated user making the request
   * @return PresenceResponse or empty if not visible
   */
  public Mono<PresenceResponse> getUserPresence(UUID targetUserId, String requesterUserId) {
    UUID requesterId = UUID.fromString(requesterUserId);

    // Self presence is always visible
    if (targetUserId.equals(requesterId)) {
      return buildPresenceResponse(targetUserId);
    }

    // Check contact status
    return userServiceClient
        .getContactStatus(targetUserId, requesterUserId)
        .flatMap(
            status -> {
              switch (status) {
                case ACCEPTED:
                  return buildPresenceResponse(targetUserId);
                case BLOCKED:
                case PENDING:
                case NOT_FOUND:
                default:
                  log.debug(
                      "Presence query for {} by {} denied: status={}",
                      targetUserId,
                      requesterUserId,
                      status);
                  return Mono.empty(); // 404
              }
            });
  }

  /**
   * Gets paginated presence for all ACCEPTED contacts of the requester.
   *
   * @param requesterUserId the authenticated user
   * @param page page number (0-based)
   * @param size page size
   * @return paginated presence list
   */
  public Mono<ContactsPresenceResponse> getContactsPresence(
      String requesterUserId, int page, int size) {
    return userServiceClient
        .getAcceptedContacts(requesterUserId)
        .flatMap(
            contactIds -> {
              if (contactIds.isEmpty()) {
                return Mono.just(new ContactsPresenceResponse(List.of(), page, size, 0, 0, false));
              }
              return Flux.fromIterable(contactIds)
                  .flatMap(this::buildPresenceResponse)
                  .collectList()
                  .map(
                      allPresence -> {
                        int totalElements = allPresence.size();
                        int totalPages = (int) Math.ceil((double) totalElements / size);
                        int fromIndex = Math.min(page * size, totalElements);
                        int toIndex = Math.min(fromIndex + size, totalElements);
                        List<PresenceResponse> pageContent =
                            allPresence.subList(fromIndex, toIndex);

                        return new ContactsPresenceResponse(
                            pageContent,
                            page,
                            size,
                            totalElements,
                            totalPages,
                            page < totalPages - 1);
                      });
            });
  }

  /** Builds a PresenceResponse for a user. Reads the last emitted presence state and lastSeenAt. */
  private Mono<PresenceResponse> buildPresenceResponse(UUID userId) {
    return presenceStateRepository
        .findByUserId(userId)
        .flatMap(
            state -> {
              String presence = state.getPresence();
              if ("ONLINE".equals(presence)) {
                return Mono.just(PresenceResponse.online(userId));
              } else {
                // OFFLINE - need lastSeenAt
                return lastSeenAt(userId);
              }
            })
        .switchIfEmpty(
            // No state record - user is OFFLINE with no lastSeenAt
            lastSeenAt(userId).defaultIfEmpty(PresenceResponse.offline(userId, null)));
  }

  private Mono<PresenceResponse> lastSeenAt(UUID userId) {
    return heartbeatRepository
        .findLatestByUserId(userId)
        .map(DeviceHeartbeat::getReceivedAt)
        .map(lastSeenAt -> PresenceResponse.offline(userId, lastSeenAt))
        .defaultIfEmpty(PresenceResponse.offline(userId, null));
  }
}
