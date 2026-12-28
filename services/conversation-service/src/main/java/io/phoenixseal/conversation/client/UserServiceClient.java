package io.phoenixseal.conversation.client;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import java.util.UUID;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Feign client for calling user-service APIs.
 * Uses Resilience4j for circuit breaker, retry, and timeout handling.
 */
@FeignClient(
    name = "user-service",
    url = "${user-service.base-url:http://localhost:8082}",
    configuration = UserServiceClientConfig.class
)
public interface UserServiceClient {

  /**
   * Get contact status between current user and another user.
   *
   * @param contactUserId the other user's ID
   * @return contact status response with status and mutualApproval flag
   */
  @GetMapping("/internal/contacts/{targetUserId}/status")
  @CircuitBreaker(name = "userService")
  @Retry(name = "userService")
  ResponseEntity<ContactStatusResponse> getContactStatus(
      @PathVariable("targetUserId") UUID contactUserId,
      @RequestHeader("X-Internal-Requester") UUID currentUserId
  );

  /**
   * Check if the current user has blocked the target user.
   *
   * @param userId the target user's ID
   * @return block check response
   */
  @GetMapping("/internal/blocks/status")
  @CircuitBreaker(name = "userService")
  @Retry(name = "userService")
  ResponseEntity<BlockCheckResponse> checkBlock(
      @RequestParam("blockedUserId") UUID userId,
      @RequestParam("blockerUserId") UUID currentUserId
  );

  /**
   * Get user profile for display purposes.
   *
   * @param userId the user's ID
   * @return user profile data
   */
  @GetMapping("/internal/users/{userId}/profile")
  @CircuitBreaker(name = "userService")
  @Retry(name = "userService")
  ResponseEntity<UserProfileResponse> getUserProfile(
      @PathVariable("userId") UUID userId,
      @RequestHeader("X-User-Id") UUID currentUserId
  );

  /**
   * Response for contact status check.
   */
  record ContactStatusResponse(
      String status, // ACCEPTED, PENDING, NONE
      boolean mutualApproval
  ) {}

  /**
   * Response for block check.
   */
  record BlockCheckResponse(
      boolean blocked
  ) {}

  /**
   * Response for user profile.
   */
  record UserProfileResponse(
      UUID userId,
      String displayName,
      String avatarUrl
  ) {}
}