package io.phoenixseal.user.repository;

import io.phoenixseal.user.model.Device;
import java.util.List;
import java.util.UUID;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.data.repository.query.Param;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Repository for devices. */
public interface DeviceRepository extends R2dbcRepository<Device, UUID> {

  /** Finds all devices for a user. */
  @Query("SELECT * FROM devices WHERE user_id = :userId")
  Flux<Device> findByUserId(@Param("userId") UUID userId);

  /** Finds the oldest device for primary-device cascade rules. */
  @Query("SELECT * FROM devices WHERE user_id = :userId ORDER BY created_at ASC LIMIT 1")
  Mono<Device> findPrimaryByUserId(@Param("userId") UUID userId);

  /** Finds a device by device ID. */
  @Query("SELECT * FROM devices WHERE device_id = :deviceId")
  Mono<Device> findByDeviceId(@Param("deviceId") UUID deviceId);

  /** Finds devices by IDs (for batch queries). */
  @Query("SELECT * FROM devices WHERE device_id IN (:deviceIds)")
  Flux<Device> findByDeviceIds(@Param("deviceIds") List<UUID> deviceIds);

  /** Updates the last_seen_at timestamp for a device. */
  @Query(
      "UPDATE devices SET last_seen_at = :lastSeenAt, updated_at = :updatedAt"
          + " WHERE device_id = :deviceId")
  Mono<Integer> updateLastSeenAt(
      @Param("deviceId") UUID deviceId,
      @Param("lastSeenAt") java.time.Instant lastSeenAt,
      @Param("updatedAt") java.time.Instant updatedAt);
}
