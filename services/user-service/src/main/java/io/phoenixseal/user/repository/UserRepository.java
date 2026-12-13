package io.phoenixseal.user.repository;

import io.phoenixseal.user.model.User;
import java.util.UUID;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.data.repository.query.Param;
import reactor.core.publisher.Mono;

/** Repository for users. */
public interface UserRepository extends R2dbcRepository<User, UUID> {

  /** Finds a user by username. */
  @org.springframework.data.r2dbc.repository.Query("SELECT * FROM users WHERE username = :username")
  Mono<User> findByUsername(@Param("username") String username);

  /** Checks if a username exists. */
  @org.springframework.data.r2dbc.repository.Query(
      "SELECT COUNT(*) FROM users WHERE username = :username")
  Mono<Long> countByUsername(@Param("username") String username);
}
