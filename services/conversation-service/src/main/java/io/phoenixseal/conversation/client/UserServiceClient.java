package io.phoenixseal.conversation.client;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import io.github.resilience4j.timelimiter.annotation.TimeLimiter;
import io.phoenixseal.common.security.UserContext;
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
    url = "${user-service.base-url:http://localhost:8081}",
    configuration = UserServiceClientConfig.class
)
public interface UserServiceClient {

  /**
   * Get contact status between current user and another user.
   *
   * @param contactUserId the other user's ID
   * @return contact status response with status and mutualApproval flag
   */
  @GetMapping("/api/v1/contacts/status")
  @CircuitBreaker(name = "userService")
  @Retry(name = "userService")
  @TimeLimiter(name = "userService")
  ResponseEntity<ContactStatusResponse> getContactStatus(
      @RequestParam("contactUserId") UUID contactUserId,
      @RequestHeader("X-User-Id") UUID currentUserId
  );

  /**
   * Check if the current user has blocked the target user.
   *
   * @param userId the target user's ID
   * @return block check response
   */
  @GetMapping("/api/v1/blocks/check")
  @CircuitBreaker(name = "userService")
  @Retry(name = "userService")
  @TimeLimiter(name = "userService")
  ResponseEntity<BlockCheckResponse> checkBlock(
      @RequestParam("userId") UUID userId,
      @RequestHeader("X-User-Id") UUID currentUserId
  );

  /**
   * Get user profile for display purposes.
   *
   * @param userId the user's ID
   * @return user profile data
   */
  @GetMapping("/api/v1/users/{userId}/profile")
  @CircuitBreaker(name = "userService")
  @Retry(name = "userService")
  @TimeLimiter(name = "userService")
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