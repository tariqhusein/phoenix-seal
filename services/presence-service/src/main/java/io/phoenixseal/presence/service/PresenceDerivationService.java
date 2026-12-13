package io.phoenixseal.presence.service;

import io.phoenixseal.presence.model.PresenceOutbox;
import io.phoenixseal.presence.model.UserPresenceState;
import io.phoenixseal.presence.repository.DeviceHeartbeatRepository;
import io.phoenixseal.presence.repository.PresenceOutboxRepository;
import io.phoenixseal.presence.repository.UserPresenceStateRepository;
import java.time.Instant;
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

  @Value("${presence.scheduler.hysteresis-cycles:2}")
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
   */
  private Mono<Void> updatePresenceState(UUID userId, String derivedPresence, Instant now) {
    return presenceStateRepository
        .findByUserId(userId)
        .defaultIfEmpty(new UserPresenceState(userId, derivedPresence, now))
        .flatMap(
            currentState -> {
              String currentPresence = currentState.getPresence();

              if (currentPresence.equals(derivedPresence)) {
                // Same state - increment consecutive count, update last_derived_at
                int newCount = currentState.getConsecutiveSameStateCount() + 1;
                return presenceStateRepository
                    .upsertPresenceState(
                        userId,
                        derivedPresence,
                        currentState.getLastEmittedAt(),
                        now,
                        newCount,
                        now)
                    .then();
              } else {
                // State changed - check hysteresis
                if (currentState.getConsecutiveSameStateCount() >= hysteresisCycles) {
                  // Enough consecutive cycles in new state - emit transition
                  log.info(
                      "Presence transition for user {}: {} -> {}",
                      userId,
                      currentPresence,
                      derivedPresence);
                  return emitPresenceEvent(userId, derivedPresence, now)
                      .then(
                          presenceStateRepository.upsertPresenceState(
                              userId,
                              derivedPresence,
                              now, // last_emitted_at updated
                              now,
                              1, // reset consecutive count
                              now))
                      .then();
                } else {
                  // Not enough consecutive cycles - keep current emitted state but update derived
                  int newCount = currentState.getConsecutiveSameStateCount() + 1;
                  return presenceStateRepository
                      .upsertPresenceState(
                          userId,
                          currentPresence, // keep emitted state
                          currentState.getLastEmittedAt(),
                          now,
                          newCount,
                          now)
                      .then();
                }
              }
            })
        .as(transactionalOperator::transactional);
  }

  /** Emits a user.presence.v1 event to the outbox. */
  private Mono<Void> emitPresenceEvent(UUID userId, String newPresence, Instant changedAt) {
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
    return heartbeatRepository.findMaxReceivedAtByUserId(userId);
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
