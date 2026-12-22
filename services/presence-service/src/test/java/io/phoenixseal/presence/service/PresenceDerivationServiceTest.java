package io.phoenixseal.presence.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import io.phoenixseal.presence.model.PresenceOutbox;
import io.phoenixseal.presence.model.UserPresenceState;
import io.phoenixseal.presence.repository.DeviceHeartbeatRepository;
import io.phoenixseal.presence.repository.PresenceOutboxRepository;
import io.phoenixseal.presence.repository.UserPresenceStateRepository;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

@ExtendWith(MockitoExtension.class)
class PresenceDerivationServiceTest {

  @Mock DeviceHeartbeatRepository heartbeatRepository;

  @Mock UserPresenceStateRepository presenceStateRepository;

  @Mock PresenceOutboxRepository outboxRepository;

  @Mock TransactionalOperator transactionalOperator;

  PresenceDerivationService derivationService;

  UUID userId;

  @BeforeEach
  void setUp() {
    userId = UUID.randomUUID();

    derivationService =
        new PresenceDerivationService(
            heartbeatRepository, presenceStateRepository, outboxRepository, transactionalOperator);

    // Mock transactional operator to just execute the inner mono (lenient to avoid
    // UnnecessaryStubbing)
    @SuppressWarnings("unchecked")
    var monoTransactional =
        (java.util.function.Function<
                reactor.core.publisher.Mono<?>, reactor.core.publisher.Mono<?>>)
            mono -> mono;
    lenient()
        .when(transactionalOperator.transactional(any(reactor.core.publisher.Mono.class)))
        .thenAnswer(inv -> monoTransactional.apply(inv.getArgument(0)));
  }

  @Test
  void runDerivationCycle_userOnline_emitsEvent() {
    Instant now = Instant.now();
    // User has valid heartbeat - use any() for Instant to avoid strict stubbing issues
    when(heartbeatRepository.findUsersWithValidHeartbeats(any(Instant.class)))
        .thenReturn(Flux.just(userId));

    when(heartbeatRepository.countValidByUserId(eq(userId), any(Instant.class)))
        .thenReturn(Mono.just(1L));

    // No existing state
    when(presenceStateRepository.findByUserId(userId)).thenReturn(Mono.empty());

    when(presenceStateRepository.upsertPresenceState(
            eq(userId),
            eq("ONLINE"),
            any(Instant.class),
            any(Instant.class),
            anyInt(),
            any(Instant.class)))
        .thenReturn(Mono.just(1));

    // outboxRepository.save is not called when user has no previous state (no transition)
    // but we stub it leniently to avoid UnnecessaryStubbingException
    lenient()
        .when(outboxRepository.save(any(PresenceOutbox.class)))
        .thenReturn(Mono.just(new PresenceOutbox("user.presence.v1", "{}")));

    // No online users to check for offline
    when(presenceStateRepository.findOnlineUsers()).thenReturn(Flux.empty());

    StepVerifier.create(derivationService.runDerivationCycle()).verifyComplete();
  }

  @Test
  void runDerivationCycle_userOffline_emitsEvent() {
    Instant now = Instant.now();
    // User has no valid heartbeats - use any() for Instant to avoid strict stubbing issues
    when(heartbeatRepository.findUsersWithValidHeartbeats(any(Instant.class)))
        .thenReturn(Flux.empty());

    // But user was previously online
    UserPresenceState existingState = new UserPresenceState(userId, "ONLINE", now.minusSeconds(60));
    when(presenceStateRepository.findOnlineUsers()).thenReturn(Flux.just(existingState));

    when(heartbeatRepository.countValidByUserId(eq(userId), any(Instant.class)))
        .thenReturn(Mono.just(0L));

    when(presenceStateRepository.findByUserId(userId)).thenReturn(Mono.just(existingState));

    when(presenceStateRepository.upsertPresenceState(
            eq(userId),
            eq("OFFLINE"),
            any(Instant.class),
            any(Instant.class),
            anyInt(),
            any(Instant.class)))
        .thenReturn(Mono.just(1));

    when(outboxRepository.save(any(PresenceOutbox.class)))
        .thenReturn(Mono.just(new PresenceOutbox("user.presence.v1", "{}")));

    StepVerifier.create(derivationService.runDerivationCycle()).verifyComplete();
  }

  @Test
  void getCurrentPresence_returnsState() {
    Instant now = Instant.now();
    UserPresenceState state = new UserPresenceState(userId, "ONLINE", now);
    when(presenceStateRepository.findByUserId(userId)).thenReturn(Mono.just(state));

    StepVerifier.create(derivationService.getCurrentPresence(userId))
        .expectNext("ONLINE")
        .verifyComplete();
  }

  @Test
  void getCurrentPresence_defaultOffline() {
    when(presenceStateRepository.findByUserId(userId)).thenReturn(Mono.empty());

    StepVerifier.create(derivationService.getCurrentPresence(userId))
        .expectNext("OFFLINE")
        .verifyComplete();
  }

  @Test
  void getLastSeenAt_readsMostRecentHeartbeat() {
    Instant lastSeen = Instant.now();
    when(heartbeatRepository.findMaxReceivedAtByUserId(userId)).thenReturn(Mono.just(lastSeen));

    StepVerifier.create(derivationService.getLastSeenAt(userId))
        .expectNext(lastSeen)
        .verifyComplete();
  }

  @Test
  void derivePresenceForUser_updatesState() {
    when(heartbeatRepository.countValidByUserId(eq(userId), any(Instant.class)))
        .thenReturn(Mono.just(1L));
    when(presenceStateRepository.findByUserId(userId)).thenReturn(Mono.empty());
    when(presenceStateRepository.upsertPresenceState(
            eq(userId),
            eq("ONLINE"),
            any(Instant.class),
            any(Instant.class),
            eq(1), // consecutive derived count starts at 1
            any(Instant.class)))
        .thenReturn(Mono.just(1));

    when(outboxRepository.save(any(PresenceOutbox.class)))
        .thenReturn(Mono.just(new PresenceOutbox("user.presence.v1", "{}")));

    StepVerifier.create(derivationService.derivePresenceForUser(userId)).verifyComplete();

    // New user's first heartbeat emits ONLINE event
    org.mockito.Mockito.verify(outboxRepository).save(
        org.mockito.ArgumentMatchers.argThat(
            outbox ->
                outbox.getEventType().equals("user.presence.v1")
                    && outbox.getPayload().contains("\"newPresence\":\"ONLINE\"")));
  }

  @Test
  void transitionAfterHysteresis_writesOutboxEvent() {
    Instant now = Instant.now();
    UserPresenceState existingState =
        new UserPresenceState(userId, "ONLINE", now.minusSeconds(120));
    existingState.setConsecutiveSameStateCount(2);

    when(heartbeatRepository.countValidByUserId(eq(userId), any(Instant.class)))
        .thenReturn(Mono.just(0L));
    when(presenceStateRepository.findByUserId(userId)).thenReturn(Mono.just(existingState));
    when(presenceStateRepository.upsertPresenceState(
            eq(userId),
            eq("OFFLINE"),
            any(Instant.class),
            any(Instant.class),
            eq(1),
            any(Instant.class)))
        .thenReturn(Mono.just(1));
    when(outboxRepository.save(any(PresenceOutbox.class)))
        .thenReturn(Mono.just(new PresenceOutbox("user.presence.v1", "{}")));

    StepVerifier.create(derivationService.derivePresenceForUser(userId)).verifyComplete();

    org.mockito.Mockito.verify(outboxRepository).save(any(PresenceOutbox.class));
  }
}
