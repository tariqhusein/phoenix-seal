package io.phoenixseal.user.repository;

import io.phoenixseal.user.model.Block;
import java.util.UUID;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.data.repository.query.Param;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Repository for one-way user blocks. */
public interface BlockRepository extends R2dbcRepository<Block, Long> {
  @Query("SELECT * FROM blocks WHERE user_id = :userId AND blocked_user_id = :blockedUserId")
  Mono<Block> findBlock(@Param("userId") UUID userId, @Param("blockedUserId") UUID blockedUserId);
  @Query("SELECT * FROM blocks WHERE user_id = :userId ORDER BY blocked_at DESC")
  Flux<Block> findByUserId(@Param("userId") UUID userId);
  @Query("DELETE FROM blocks WHERE user_id = :userId AND blocked_user_id = :blockedUserId")
  Mono<Integer> deleteBlock(@Param("userId") UUID userId, @Param("blockedUserId") UUID blockedUserId);
}
