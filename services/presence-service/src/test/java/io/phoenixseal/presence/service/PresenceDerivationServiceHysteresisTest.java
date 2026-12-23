package io.phoenixseal.presence.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.phoenixseal.presence.model.PresenceOutbox;
import io.phoenixseal.presence.model.UserPresenceState;
import io.phoenixseal.presence.repository.DeviceHeartbeatRepository;
import io.phoenixseal.presence.repository.PresenceOutboxRepository;
import io.phoenixseal.presence.repository.UserPresenceStateRepository;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/**
 * Hysteresis-specific tests for {@link PresenceDerivationService}.
 *
 * <p>Each test builds its own service instance with dedicated mocks (no shared lenient stubs in
 * {@code @BeforeEach}) to avoid mock isolation interference between tests.
 */
@MockitoSettings(strictness = Strictness.LENIENT)
class PresenceDerivationServiceHysteresisTest {

  private DeviceHeartbeatRepository mockHbRepo() {
    return org.mockito.Mockito.mock(DeviceHeartbeatRepository.class);
  }

  private UserPresenceStateRepository mockPsRepo() {
    return org.mockito.Mockito.mock(UserPresenceStateRepository.class);
  }

  private PresenceOutboxRepository mockOutboxRepo() {
    return org.mockito.Mockito.mock(PresenceOutboxRepository.class);
  }

  private TransactionalOperator mockTx() {
    return org.mockito.Mockito.mock(TransactionalOperator.class);
  }

  private void stubPassThrough(TransactionalOperator tx) {
    lenient()
        .when(tx.transactional(any(Mono.class)))
        .thenAnswer(inv -> inv.getArgument(0));
  }

  private PresenceDerivationService newService(
      DeviceHeartbeatRepository hbRepo,
      UserPresenceStateRepository psRepo,
      PresenceOutboxRepository outboxRepo,
      TransactionalOperator tx) {
    return new PresenceDerivationService(
        hbRepo, psRepo, outboxRepo, tx);
  }

  @Test
  void hysteresisNotMet_derivedOfflineOnce_staysOnline_noEvent() {
    UUID testUserId = UUID.randomUUID();
    Instant now = Instant.now();

    // Existing state: ONLINE, consecutiveDerivedCount = 0
    UserPresenceState existingState =
        new UserPresenceState(testUserId, "ONLINE", now.minusSeconds(60));
    existingState.setConsecutiveSameStateCount(0);

    DeviceHeartbeatRepository hbRepo = mockHbRepo();
    when(hbRepo.countValidByUserId(eq(testUserId), any(Instant.class)))
        .thenReturn(Mono.just(0L));

    UserPresenceStateRepository psRepo = mockPsRepo();
    lenient().when(psRepo.findByUserId(any(UUID.class)))
        .thenReturn(Mono.just(existingState));

    // When hysteresis not met, keep current emitted state (ONLINE) and increment count
    lenient().when(psRepo.upsertPresenceState(
            any(UUID.class), anyString(), any(Instant.class),
            any(Instant.class), anyInt(), any(Instant.class)))
        .thenReturn(Mono.just(1));

    PresenceOutboxRepository outboxRepo = mockOutboxRepo();
    TransactionalOperator tx = mockTx();
    stubPassThrough(tx);

    PresenceDerivationService service =
        newService(hbRepo, psRepo, outboxRepo, tx);
    ReflectionTestUtils.setField(service, "hysteresisCycles", 2);

    // Hysteresis threshold = 2, so newDerivedCount = 0+1 = 1 < 2 -> no transition
    StepVerifier.create(service.derivePresenceForUser(testUserId))
        .verifyComplete();

    // No event should be emitted
    verify(outboxRepo, never()).save(any(PresenceOutbox.class));
  }

  @Test
  void hysteresisMet_afterTwoDerivedOffline_transitionsToOffline_emitsEvent() {
    UUID testUserId = UUID.randomUUID();
    Instant now = Instant.now();

    // Existing state: ONLINE, consecutiveDerivedCount = 1
    UserPresenceState existingState =
        new UserPresenceState(testUserId, "ONLINE", now.minusSeconds(60));
    existingState.setConsecutiveSameStateCount(1);

    DeviceHeartbeatRepository hbRepo = mockHbRepo();
    when(hbRepo.countValidByUserId(eq(testUserId), any(Instant.class)))
        .thenReturn(Mono.just(0L));

    UserPresenceStateRepository psRepo = mockPsRepo();
    lenient().when(psRepo.findByUserId(testUserId))
        .thenReturn(Mono.just(existingState));

    PresenceOutboxRepository outboxRepo = mockOutboxRepo();
    TransactionalOperator tx = mockTx();
    stubPassThrough(tx);

    when(psRepo.upsertPresenceState(
            eq(testUserId),
            eq("OFFLINE"),
            any(Instant.class),
            any(Instant.class),
            eq(1),
            any(Instant.class)))
        .thenReturn(Mono.just(1));
    when(outboxRepo.save(any(PresenceOutbox.class)))
        .thenReturn(Mono.just(new PresenceOutbox("user.presence.v1", "{}")));

    PresenceDerivationService service =
        newService(hbRepo, psRepo, outboxRepo, tx);
    ReflectionTestUtils.setField(service, "hysteresisCycles", 2);

    // Hysteresis threshold = 2, so newDerivedCount = 1+1 = 2 >= 2 -> fires
    StepVerifier.create(service.derivePresenceForUser(testUserId))
        .verifyComplete();

    verify(outboxRepo).save(org.mockito.ArgumentMatchers.argThat(outbox ->
        outbox.getEventType().equals("user.presence.v1")
            && outbox.getPayload().contains("\"newPresence\":\"OFFLINE\"")));
  }

  @Test
  void absentState_firstHeartbeat_emitsOnlineImmediately() {
    UUID testUserId = UUID.randomUUID();

    DeviceHeartbeatRepository hbRepo = mockHbRepo();
    when(hbRepo.countValidByUserId(eq(testUserId), any(Instant.class)))
        .thenReturn(Mono.just(1L));

    UserPresenceStateRepository psRepo = mockPsRepo();
    when(psRepo.findByUserId(testUserId))
        .thenReturn(Mono.empty());

    PresenceOutboxRepository outboxRepo = mockOutboxRepo();
    TransactionalOperator tx = mockTx();
    stubPassThrough(tx);

    when(psRepo.upsertPresenceState(
            eq(testUserId),
            eq("ONLINE"),
            any(Instant.class),
            any(Instant.class),
            eq(1),
            any(Instant.class)))
        .thenReturn(Mono.just(1));
    when(outboxRepo.save(any(PresenceOutbox.class)))
        .thenReturn(Mono.just(new PresenceOutbox("user.presence.v1", "{}")));

    PresenceDerivationService service =
        newService(hbRepo, psRepo, outboxRepo, tx);

    StepVerifier.create(service.derivePresenceForUser(testUserId))
        .verifyComplete();

    verify(outboxRepo).save(org.mockito.ArgumentMatchers.argThat(outbox ->
        outbox.getEventType().equals("user.presence.v1")
            && outbox.getPayload().contains("\"newPresence\":\"ONLINE\"")));
  }

  @Test
  void absentState_noHeartbeat_storesOffline_noEvent() {
    UUID testUserId = UUID.randomUUID();

    DeviceHeartbeatRepository hbRepo = mockHbRepo();
    when(hbRepo.countValidByUserId(eq(testUserId), any(Instant.class)))
        .thenReturn(Mono.just(0L));

    UserPresenceStateRepository psRepo = mockPsRepo();
    when(psRepo.findByUserId(testUserId))
        .thenReturn(Mono.empty());

    PresenceOutboxRepository outboxRepo = mockOutboxRepo();
    TransactionalOperator tx = mockTx();
    stubPassThrough(tx);

    when(psRepo.upsertPresenceState(
            eq(testUserId),
            eq("OFFLINE"),
            any(Instant.class),
            any(Instant.class),
            eq(1),
            any(Instant.class)))
        .thenReturn(Mono.just(1));

    PresenceDerivationService service =
        newService(hbRepo, psRepo, outboxRepo, tx);

    StepVerifier.create(service.derivePresenceForUser(testUserId))
        .verifyComplete();

    verify(outboxRepo, never()).save(any(PresenceOutbox.class));
  }

  @Test
  void existingState_sameDerivedOnline_incrementsConsecutiveCount_noEvent() {
    UUID testUserId = UUID.randomUUID();
    Instant now = Instant.now();
    Instant lastEmittedAt = now.minusSeconds(120);

    UserPresenceState existingState =
        new UserPresenceState(testUserId, "ONLINE", lastEmittedAt);
    existingState.setConsecutiveSameStateCount(3);

    DeviceHeartbeatRepository hbRepo = mockHbRepo();
    when(hbRepo.countValidByUserId(eq(testUserId), any(Instant.class)))
        .thenReturn(Mono.just(1L));

    UserPresenceStateRepository psRepo = mockPsRepo();
    when(psRepo.findByUserId(testUserId))
        .thenReturn(Mono.just(existingState));
    when(psRepo.upsertPresenceState(
            eq(testUserId),
            eq("ONLINE"),
            eq(lastEmittedAt),
            any(Instant.class),
            eq(4),
            any(Instant.class)))
        .thenReturn(Mono.just(1));

    PresenceOutboxRepository outboxRepo = mockOutboxRepo();
    TransactionalOperator tx = mockTx();
    stubPassThrough(tx);

    PresenceDerivationService service =
        newService(hbRepo, psRepo, outboxRepo, tx);

    StepVerifier.create(service.derivePresenceForUser(testUserId))
        .verifyComplete();

    verify(psRepo).upsertPresenceState(
        eq(testUserId),
        eq("ONLINE"),
        eq(lastEmittedAt),
        any(Instant.class),
        eq(4),
        any(Instant.class));
    verify(outboxRepo, never()).save(any(PresenceOutbox.class));
  }

  @Test
  void existingState_offlineToOnline_emitsImmediatelyAndResetsCount() {
    UUID testUserId = UUID.randomUUID();
    Instant now = Instant.now();

    UserPresenceState existingState =
        new UserPresenceState(testUserId, "OFFLINE", now.minusSeconds(120));
    existingState.setConsecutiveSameStateCount(2);

    DeviceHeartbeatRepository hbRepo = mockHbRepo();
    when(hbRepo.countValidByUserId(eq(testUserId), any(Instant.class)))
        .thenReturn(Mono.just(1L));

    UserPresenceStateRepository psRepo = mockPsRepo();
    when(psRepo.findByUserId(testUserId))
        .thenReturn(Mono.just(existingState));
    when(psRepo.upsertPresenceState(
            eq(testUserId),
            eq("ONLINE"),
            any(Instant.class),
            any(Instant.class),
            eq(1),
            any(Instant.class)))
        .thenReturn(Mono.just(1));

    PresenceOutboxRepository outboxRepo = mockOutboxRepo();
    TransactionalOperator tx = mockTx();
    stubPassThrough(tx);

    when(outboxRepo.save(any(PresenceOutbox.class)))
        .thenReturn(Mono.just(new PresenceOutbox("user.presence.v1", "{}")));

    PresenceDerivationService service =
        newService(hbRepo, psRepo, outboxRepo, tx);
    ReflectionTestUtils.setField(service, "hysteresisCycles", 2);

    StepVerifier.create(service.derivePresenceForUser(testUserId))
        .verifyComplete();

    verify(outboxRepo).save(org.mockito.ArgumentMatchers.argThat(outbox ->
        outbox.getEventType().equals("user.presence.v1")
            && outbox.getPayload().contains("\"newPresence\":\"ONLINE\"")));
    verify(psRepo).upsertPresenceState(
        eq(testUserId),
        eq("ONLINE"),
        any(Instant.class),
        any(Instant.class),
        eq(1),
        any(Instant.class));
  }
}
