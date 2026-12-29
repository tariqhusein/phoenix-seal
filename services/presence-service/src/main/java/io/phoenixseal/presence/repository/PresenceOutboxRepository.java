package io.phoenixseal.presence.repository;

import io.phoenixseal.presence.model.PresenceOutbox;
import java.time.Instant;
import java.util.List;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.data.repository.query.Param;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Repository for the presence event outbox. */
public interface PresenceOutboxRepository extends R2dbcRepository<PresenceOutbox, Long> {

  /** Finds unpublished outbox events, ordered by creation time. */
  @Query(
      """
      SELECT * FROM presence_outbox
      WHERE published_at IS NULL
      ORDER BY created_at ASC
      LIMIT :limit
      """)
  Flux<PresenceOutbox> findUnpublished(@Param("limit") int limit);

  /** Marks outbox events as published. */
  @Modifying
  @Query(
      """
      UPDATE presence_outbox
      SET published_at = :publishedAt
      WHERE id IN (:ids)
      """)
  Mono<Integer> markPublished(
      @Param("ids") List<Long> ids, @Param("publishedAt") Instant publishedAt);

  /** Increments retry count and records error for failed publishes. */
  @Modifying
  @Query(
      """
      UPDATE presence_outbox
      SET retry_count = retry_count + 1, last_error = :error
      WHERE id = :id
      """)
  Mono<Integer> incrementRetry(@Param("id") Long id, @Param("error") String error);

  /** Deletes old published events (cleanup). */
  @Modifying
  @Query("DELETE FROM presence_outbox WHERE published_at IS NOT NULL AND published_at < :cutoff")
  Mono<Integer> deleteOldPublished(@Param("cutoff") Instant cutoff);
}
