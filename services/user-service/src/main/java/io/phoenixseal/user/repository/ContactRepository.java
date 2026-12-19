package io.phoenixseal.user.repository;

import io.phoenixseal.user.model.Contact;
import java.util.UUID;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.data.repository.query.Param;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Repository for contacts. */
public interface ContactRepository extends R2dbcRepository<Contact, Long> {

  /** Finds a contact relationship between two users. */
  @Query("SELECT * FROM contacts WHERE user_id = :userId AND contact_user_id = :contactUserId")
  Mono<Contact> findByUserIdAndContactUserId(
      @Param("userId") UUID userId, @Param("contactUserId") UUID contactUserId);

  /** Finds all contacts for a user with a specific status. */
  @Query("SELECT * FROM contacts WHERE user_id = :userId AND status = :status")
  Flux<Contact> findByUserIdAndStatus(@Param("userId") UUID userId, @Param("status") String status);

  /** Finds all contacts ordered newest first. */
  @Query("SELECT * FROM contacts WHERE user_id = :userId ORDER BY created_at DESC")
  Flux<Contact> findByUserId(@Param("userId") UUID userId);

  /** Removes one contact owned by a user. */
  @Query("DELETE FROM contacts WHERE user_id = :userId AND contact_user_id = :contactUserId")
  Mono<Integer> deleteByUsers(
      @Param("userId") UUID userId, @Param("contactUserId") UUID contactUserId);

  /** Finds all ACCEPTED contacts for a user. */
  @Query("SELECT * FROM contacts WHERE user_id = :userId AND status = 'ACCEPTED'")
  Flux<Contact> findAcceptedContacts(@Param("userId") UUID userId);

  /** Gets the contact status between two users. Returns the status from user_id's perspective. */
  @Query("SELECT status FROM contacts WHERE user_id = :userId AND contact_user_id = :contactUserId")
  Mono<String> getContactStatus(
      @Param("userId") UUID userId, @Param("contactUserId") UUID contactUserId);

  /** Checks if a contact relationship exists. */
  @Query(
      "SELECT COUNT(*) FROM contacts WHERE user_id = :userId AND contact_user_id = :contactUserId")
  Mono<Long> countByUserIdAndContactUserId(
      @Param("userId") UUID userId, @Param("contactUserId") UUID contactUserId);
}
