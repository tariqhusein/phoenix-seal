package io.phoenixseal.presence.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import io.phoenixseal.presence.client.UserServiceClient;
import io.phoenixseal.presence.client.dto.ContactStatus;
import io.phoenixseal.presence.model.DeviceHeartbeat;
import io.phoenixseal.presence.model.UserPresenceState;
import io.phoenixseal.presence.repository.DeviceHeartbeatRepository;
import io.phoenixseal.presence.repository.UserPresenceStateRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

@ExtendWith(MockitoExtension.class)
class PresenceQueryServiceTest {

  @Mock UserPresenceStateRepository presenceStateRepository;

  @Mock DeviceHeartbeatRepository heartbeatRepository;

  @Mock UserServiceClient userServiceClient;

  PresenceQueryService queryService;

  UUID userId;
  UUID contactId;
  String requesterUserId;
  Instant now;

  @BeforeEach
  void setUp() {
    userId = UUID.randomUUID();
    contactId = UUID.randomUUID();
    requesterUserId = userId.toString();
    now = Instant.now();

    queryService =
        new PresenceQueryService(presenceStateRepository, heartbeatRepository, userServiceClient);

    // Lenient stub for findLatestByUserId to avoid UnnecessaryStubbing
    lenient()
        .when(heartbeatRepository.findLatestByUserId(any(UUID.class)))
        .thenReturn(
            Mono.just(
                new DeviceHeartbeat(
                    UUID.randomUUID(), UUID.randomUUID(), now.minusSeconds(50), 30)));
  }

  @Test
  void getUserPresence_self_alwaysVisible() {
    UserPresenceState state = new UserPresenceState(userId, "ONLINE", now);
    when(presenceStateRepository.findByUserId(userId)).thenReturn(Mono.just(state));

    StepVerifier.create(queryService.getUserPresence(userId, requesterUserId))
        .expectNextMatches(
            response ->
                response.userId().equals(userId)
                    && "ONLINE".equals(response.presence())
                    && response.lastSeenAt() == null)
        .verifyComplete();
  }

  @Test
  void getUserPresence_acceptedContact_visible() {
    when(userServiceClient.getContactStatus(contactId, requesterUserId))
        .thenReturn(Mono.just(ContactStatus.ACCEPTED));

    UserPresenceState state = new UserPresenceState(contactId, "OFFLINE", now.minusSeconds(100));
    when(presenceStateRepository.findByUserId(contactId)).thenReturn(Mono.just(state));

    when(heartbeatRepository.findLatestByUserId(contactId))
        .thenReturn(Mono.just(new DeviceHeartbeat(contactId, contactId, now.minusSeconds(50), 30)));

    StepVerifier.create(queryService.getUserPresence(contactId, requesterUserId))
        .expectNextMatches(
            response ->
                response.userId().equals(contactId)
                    && "OFFLINE".equals(response.presence())
                    && response.lastSeenAt() != null)
        .verifyComplete();
  }

  @Test
  void getUserPresence_blockedContact_returnsEmpty() {
    when(userServiceClient.getContactStatus(contactId, requesterUserId))
        .thenReturn(Mono.just(ContactStatus.BLOCKED));

    StepVerifier.create(queryService.getUserPresence(contactId, requesterUserId))
        .verifyComplete(); // Empty = 404
  }

  @Test
  void getUserPresence_pendingContact_returnsEmpty() {
    when(userServiceClient.getContactStatus(contactId, requesterUserId))
        .thenReturn(Mono.just(ContactStatus.PENDING));

    StepVerifier.create(queryService.getUserPresence(contactId, requesterUserId)).verifyComplete();
  }

  @Test
  void getUserPresence_nonContact_returnsEmpty() {
    when(userServiceClient.getContactStatus(contactId, requesterUserId))
        .thenReturn(Mono.just(ContactStatus.NOT_FOUND));

    StepVerifier.create(queryService.getUserPresence(contactId, requesterUserId)).verifyComplete();
  }

  @Test
  void getContactsPresence_returnsPaginated() {
    UUID contact1 = UUID.randomUUID();
    UUID contact2 = UUID.randomUUID();

    when(userServiceClient.getAcceptedContacts(requesterUserId))
        .thenReturn(Mono.just(List.of(contact1, contact2)));

    when(presenceStateRepository.findByUserId(contact1))
        .thenReturn(Mono.just(new UserPresenceState(contact1, "ONLINE", now)));

    when(presenceStateRepository.findByUserId(contact2))
        .thenReturn(Mono.just(new UserPresenceState(contact2, "OFFLINE", now.minusSeconds(100))));

    // findLatestByUserId is already stubbed leniently in setUp

    StepVerifier.create(queryService.getContactsPresence(requesterUserId, 0, 50))
        .expectNextMatches(
            response ->
                response.presence().size() == 2
                    && response.totalElements() == 2
                    && response.page() == 0
                    && response.size() == 50)
        .verifyComplete();
  }

  @Test
  void getContactsPresence_emptyList() {
    when(userServiceClient.getAcceptedContacts(requesterUserId)).thenReturn(Mono.just(List.of()));

    StepVerifier.create(queryService.getContactsPresence(requesterUserId, 0, 50))
        .expectNextMatches(
            response -> response.presence().isEmpty() && response.totalElements() == 0)
        .verifyComplete();
  }
}
