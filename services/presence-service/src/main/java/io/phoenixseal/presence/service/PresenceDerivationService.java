package io.phoenixseal.presence.service;

import io.phoenixseal.presence.model.PresenceOutbox;
import io.phoenixseal.presence.model.UserPresenceState;
import io.phoenixseal.presence.repository.DeviceHeartbeatRepository;
import io.phoenixseal.presence.repository.PresenceOutboxRepository;
import io.phoenixseal.presence.repository.UserPresenceStateRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

/**
 * Service for deriving user presence from device heartbeats and emitting presence events. Runs
 * periodically to check for presence transitions.
 */
@Service
public class PresenceDerivationService {

  private static final Logger log = LoggerFactory.getLogger(PresenceDerivationService.class);

  private final DeviceHeartbeatRepository heartbeatRepository;
  private final UserPresenceStateRepository presenceStateRepository;
  private final PresenceOutboxRepository outboxRepository;
  private final TransactionalOperator transactionalOperator;

  @Value("${presence.scheduler.hysteresis-cycles:0}")
  private int hysteresisCycles;

  /**
   * Creates the presence derivation service.
   *
   * @param heartbeatRepository repository for device heartbeats
   * @param presenceStateRepository repository for derived presence state
   * @param outboxRepository repository for outbox events
   * @param transactionalOperator operator for reactive transactions
   */
  public PresenceDerivationService(
      DeviceHeartbeatRepository heartbeatRepository,
      UserPresenceStateRepository presenceStateRepository,
      PresenceOutboxRepository outboxRepository,
      TransactionalOperator transactionalOperator) {
    this.heartbeatRepository = heartbeatRepository;
    this.presenceStateRepository = presenceStateRepository;
    this.outboxRepository = outboxRepository;
    this.transactionalOperator = transactionalOperator;
  }

  /**
   * Runs a single derivation cycle for all users with recent heartbeats. Called by the scheduler.
   */
  public Mono<Void> runDerivationCycle() {
    Instant now = Instant.now();
    log.debug("Starting presence derivation cycle at {}", now);

    return heartbeatRepository
        .findUsersWithValidHeartbeats(now)
        .flatMap(userId -> processUserPresence(userId, now))
        .then(processOfflineUsers(now))
        .doOnSuccess(v -> log.debug("Completed presence derivation cycle"))
        .doOnError(e -> log.error("Presence derivation cycle failed", e));
  }

  /** Processes presence for a single user who has at least one valid heartbeat. */
  private Mono<Void> processUserPresence(UUID userId, Instant now) {
    return heartbeatRepository
        .countValidByUserId(userId, now)
        .flatMap(
            validCount -> {
              String derivedPresence = validCount > 0 ? "ONLINE" : "OFFLINE";
              return updatePresenceState(userId, derivedPresence, now);
            });
  }

  /**
   * Processes users who may have gone offline (no valid heartbeats). We need to check all users who
   * were previously ONLINE.
   */
  private Mono<Void> processOfflineUsers(Instant now) {
    return presenceStateRepository
        .findOnlineUsers()
        .flatMap(
            state -> {
              UUID userId = state.getUserId();
              return heartbeatRepository
                  .countValidByUserId(userId, now)
                  .flatMap(
                      validCount -> {
                        if (validCount == 0) {
                          return updatePresenceState(userId, "OFFLINE", now);
                        }
                        return Mono.empty();
                      });
            })
        .then();
  }

  /**
   * Updates the presence state for a user and emits an event if there's a transition. Uses
   * hysteresis to prevent flapping at TTL boundaries.
   *
   * <p>Hysteresis behavior:
   * <ul>
   *   <li>ONLINE transitions are immediate (no hysteresis) to meet the 5s ONLINE detection target.
   *   <li>OFFLINE transitions require {@code hysteresisCycles} consecutive OFFLINE samples to
   *       prevent flap at TTL boundaries.
   *   <li>An absent presence state row is treated as "no emitted state" — the first ONLINE
   *       derivation emits immediately.
   * </ul>
   */
  private Mono<Void> updatePresenceState(UUID userId, String derivedPresence, Instant now) {
    // Handle absent state row first: no emitted state exists. Wrap the lookup so an
    // existing row and an absent row are distinguished before flatMapping; the handlers
    // return Mono<Void>, which is empty on completion and would otherwise re-trigger
    // switchIfEmpty after handling an existing state.
    return presenceStateRepository
        .findByUserId(userId)
        .map(Optional::of)
        .defaultIfEmpty(Optional.<UserPresenceState>empty())
        .flatMap(
            existingState ->
                existingState
                    .map(state -> handleExistingState(state, derivedPresence, now))
                    .orElseGet(() -> handleAbsentState(userId, derivedPresence, now)))
        .as(transactionalOperator::transactional);
  }

  /** Handles update when a presence state row already exists. */
  private Mono<Void> handleExistingState(
      UserPresenceState currentState, String derivedPresence, Instant now) {
    String currentPresence = currentState.getPresence();

    if (currentPresence.equals(derivedPresence)) {
      // Same state - increment consecutive derived count, update last_derived_at
      int newCount = currentState.getConsecutiveSameStateCount() + 1;
      return presenceStateRepository
          .upsertPresenceState(
              currentState.getUserId(),
              derivedPresence,
              currentState.getLastEmittedAt(),
              now,
              newCount,
              now)
          .then();
    } else {
      // State changed - check hysteresis
      // Repurpose consecutiveSameStateCount to mean "consecutive samples of the
      // derived state". On transition, reset to 1. Hysteresis applies ONLY when
      // derived is OFFLINE.
      if ("ONLINE".equals(derivedPresence)) {
        // ONLINE transition is immediate - emit event
        log.info(
            "Presence transition for user {}: {} -> {}",
            currentState.getUserId(),
            currentPresence,
            derivedPresence);
        return emitPresenceEvent(currentState.getUserId(), derivedPresence, now)
            .then(
                presenceStateRepository
                    .upsertPresenceState(
                        currentState.getUserId(),
                        derivedPresence,
                        now, // last_emitted_at updated
                        now,
                        1, // reset consecutive derived count
                        now)
                    .then());
      } else {
        // Candidate is OFFLINE - apply hysteresis
        int newDerivedCount = currentState.getConsecutiveSameStateCount() + 1;
        if (newDerivedCount >= hysteresisCycles) {
          // Enough consecutive OFFLINE samples - emit transition
          log.info(
              "Presence transition for user {}: {} -> {}",
              currentState.getUserId(),
              currentPresence,
              derivedPresence);
          return emitPresenceEvent(currentState.getUserId(), derivedPresence, now)
              .then(
                  presenceStateRepository
                      .upsertPresenceState(
                          currentState.getUserId(),
                          derivedPresence,
                          now, // last_emitted_at updated
                          now,
                          1, // reset consecutive derived count
                          now)
                      .then());
        } else {
          // Not enough consecutive OFFLINE samples - keep current emitted state
          return presenceStateRepository
              .upsertPresenceState(
                  currentState.getUserId(),
                  currentPresence, // keep emitted state
                  currentState.getLastEmittedAt(),
                  now,
                  newDerivedCount,
                  now)
              .then();
        }
      }
    }
  }

  /** Handles the case where no presence state row exists yet. */
  private Mono<Void> handleAbsentState(UUID userId, String derivedPresence, Instant now) {
    if ("ONLINE".equals(derivedPresence)) {
      // First heartbeat for a new user - emit ONLINE immediately
      log.info("Presence transition for user {}: <none> -> {}", userId, derivedPresence);
      return emitPresenceEvent(userId, derivedPresence, now)
          .then(
              presenceStateRepository
                  .upsertPresenceState(
                      userId,
                      derivedPresence,
                      now, // last_emitted_at
                      now, // last_derived_at
                      1, // consecutive derived count starts at 1
                      now)
                  .then());
    } else {
      // No state and derived OFFLINE - shouldn't happen for heartbeat-triggered,
      // but handle gracefully: store state without emitting
      return presenceStateRepository
          .upsertPresenceState(userId, derivedPresence, now, now, 1, now)
          .then();
    }
  }

  /** Emits a user.presence.v1 event to the outbox. */
  Mono<Void> emitPresenceEvent(UUID userId, String newPresence, Instant changedAt) {
    String payload =
        String.format(
            "{\"userId\":\"%s\",\"newPresence\":\"%s\",\"changedAt\":\"%s\"}",
            userId, newPresence, changedAt.toString());

    PresenceOutbox outbox = new PresenceOutbox("user.presence.v1", payload);
    return outboxRepository.save(outbox).then();
  }

  /**
   * Gets the current derived presence for a user (for query endpoints). This reads the last emitted
   * state for consistency.
   */
  public Mono<String> getCurrentPresence(UUID userId) {
    return presenceStateRepository
        .findByUserId(userId)
        .map(UserPresenceState::getPresence)
        .defaultIfEmpty("OFFLINE");
  }

  /** Gets the last seen timestamp for a user (max received_at across devices). */
  public Mono<Instant> getLastSeenAt(UUID userId) {
    return heartbeatRepository
        .findLatestByUserId(userId)
        .map(io.phoenixseal.presence.model.DeviceHeartbeat::getReceivedAt);
  }

  /**
   * Forces a presence derivation for a specific user (e.g., after a heartbeat). Used to achieve <5s
   * ONLINE detection after heartbeat.
   */
  public Mono<Void> derivePresenceForUser(UUID userId) {
    Instant now = Instant.now();
    return processUserPresence(userId, now);
  }
}
