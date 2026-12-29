package io.phoenixseal.presence.repository;

import io.phoenixseal.presence.model.DeviceHeartbeat;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.data.repository.query.Param;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Repository for device heartbeat records. Provides upsert semantics and queries for presence
 * derivation.
 */
public interface DeviceHeartbeatRepository extends R2dbcRepository<DeviceHeartbeat, UUID> {

  /** Upserts a heartbeat record. Inserts new or updates existing record for the device. */
  @Modifying
  @Query(
      """
      INSERT INTO device_heartbeat (device_id, user_id, received_at, ttl_seconds, created_at, updated_at)
      VALUES (:deviceId, :userId, :receivedAt, :ttlSeconds, :createdAt, :updatedAt)
      ON CONFLICT (device_id) DO UPDATE SET
          user_id = EXCLUDED.user_id,
          received_at = EXCLUDED.received_at,
          ttl_seconds = EXCLUDED.ttl_seconds,
          updated_at = EXCLUDED.updated_at
      """)
  Mono<Integer> upsertHeartbeat(
      @Param("deviceId") UUID deviceId,
      @Param("userId") UUID userId,
      @Param("receivedAt") Instant receivedAt,
      @Param("ttlSeconds") int ttlSeconds,
      @Param("createdAt") Instant createdAt,
      @Param("updatedAt") Instant updatedAt);

  /** Finds all heartbeats for a user. */
  @Query("SELECT * FROM device_heartbeat WHERE user_id = :userId")
  Flux<DeviceHeartbeat> findByUserId(@Param("userId") UUID userId);

  /** Finds all heartbeats that are still valid (not expired) for a user. */
  @Query(
      """
      SELECT * FROM device_heartbeat
      WHERE user_id = :userId
      AND received_at + (ttl_seconds || ' seconds')::interval > :now
      """)
  Flux<DeviceHeartbeat> findValidByUserId(@Param("userId") UUID userId, @Param("now") Instant now);

  /**
   * Finds all users who have at least one valid heartbeat. Used by the derivation scheduler to
   * efficiently find users to process.
   */
  @Query(
      """
      SELECT DISTINCT user_id FROM device_heartbeat
      WHERE received_at + (ttl_seconds || ' seconds')::interval > :now
      """)
  Flux<UUID> findUsersWithValidHeartbeats(@Param("now") Instant now);

  /**
   * Gets the most recent heartbeat row for a user (used for lastSeenAt when offline). Returns an
   * entity instead of a scalar aggregate: Spring Data R2DBC cannot map a null scalar row (a user
   * with no heartbeats) into {@code Mono<Instant>}, while an empty entity result completes the
   * mono empty.
   */
  @Query(
      "SELECT * FROM device_heartbeat WHERE user_id = :userId ORDER BY received_at DESC LIMIT 1")
  Mono<DeviceHeartbeat> findLatestByUserId(@Param("userId") UUID userId);

  /** Deletes expired heartbeats (cleanup). */
  @Modifying
  @Query(
      """
      DELETE FROM device_heartbeat
      WHERE received_at + (ttl_seconds || ' seconds')::interval <= :now
      """)
  Mono<Integer> deleteExpired(@Param("now") Instant now);

  /** Counts valid heartbeats for a user. */
  @Query(
      """
      SELECT COUNT(*) FROM device_heartbeat
      WHERE user_id = :userId
      AND received_at + (ttl_seconds || ' seconds')::interval > :now
      """)
  Mono<Long> countValidByUserId(@Param("userId") UUID userId, @Param("now") Instant now);

  /** Finds heartbeat by device ID. */
  @Query("SELECT * FROM device_heartbeat WHERE device_id = :deviceId")
  Mono<DeviceHeartbeat> findByDeviceId(@Param("deviceId") UUID deviceId);
}
