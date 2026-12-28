package io.phoenixseal.presence.repository;

import io.phoenixseal.presence.model.UserPresenceState;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.data.repository.query.Param;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Repository for user presence state tracking. */
public interface UserPresenceStateRepository extends R2dbcRepository<UserPresenceState, UUID> {

  /** Upserts a presence state record. */
  @Modifying
  @Query(
      """
      INSERT INTO user_presence_state (user_id, presence, last_emitted_at, last_derived_at, consecutive_same_state_count, updated_at)
      VALUES (:userId, :presence, :lastEmittedAt, :lastDerivedAt, :consecutiveSameStateCount, :updatedAt)
      ON CONFLICT (user_id) DO UPDATE SET
          presence = EXCLUDED.presence,
          last_emitted_at = EXCLUDED.last_emitted_at,
          last_derived_at = EXCLUDED.last_derived_at,
          consecutive_same_state_count = EXCLUDED.consecutive_same_state_count,
          updated_at = EXCLUDED.updated_at
      """)
  Mono<Integer> upsertPresenceState(
      @Param("userId") UUID userId,
      @Param("presence") String presence,
      @Param("lastEmittedAt") Instant lastEmittedAt,
      @Param("lastDerivedAt") Instant lastDerivedAt,
      @Param("consecutiveSameStateCount") int consecutiveSameStateCount,
      @Param("updatedAt") Instant updatedAt);

  /** Finds presence state by user ID. */
  @Query("SELECT * FROM user_presence_state WHERE user_id = :userId")
  Mono<UserPresenceState> findByUserId(@Param("userId") UUID userId);

  /** Finds all presence states (for batch processing). */
  @Query("SELECT * FROM user_presence_state")
  Flux<UserPresenceState> findAllStates();

  /** Finds users who are currently ONLINE. */
  @Query("SELECT * FROM user_presence_state WHERE presence = 'ONLINE'")
  Flux<UserPresenceState> findOnlineUsers();
}
