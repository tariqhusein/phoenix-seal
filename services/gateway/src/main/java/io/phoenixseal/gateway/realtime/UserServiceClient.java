package io.phoenixseal.gateway.realtime;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import io.github.resilience4j.timelimiter.annotation.TimeLimiter;
import java.util.UUID;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;

/** Feign client for calling user-service internal APIs. */
@FeignClient(
    name = "user-service",
    url = "${phoenixseal.routes.user-service-uri:http://localhost:8082}",
    configuration = UserServiceClientConfig.class)
public interface UserServiceClient {

  /**
   * Gets contact status between current user and another user. Used for presence push filtering
   * (ACCEPTED contacts only).
   *
   * @param targetUserId the target user's ID
   * @param viewerUserId the viewer's user ID
   * @return contact status response
   */
  @GetMapping("/internal/contacts/{targetUserId}/status")
  @CircuitBreaker(name = "userService")
  @Retry(name = "userService")
  @TimeLimiter(name = "userService")
  ResponseEntity<ContactStatusResponse> getContactStatus(
      @PathVariable("targetUserId") UUID targetUserId,
      @RequestHeader("X-Internal-Requester") String viewerUserId);

  /**
   * Gets device info for a device ID. Internal endpoint.
   *
   * @param deviceId the device ID
   * @return device info response
   */
  @GetMapping("/internal/devices/{deviceId}")
  @CircuitBreaker(name = "userService")
  @Retry(name = "userService")
  @TimeLimiter(name = "userService")
  ResponseEntity<DeviceInfoResponse> getDeviceInfo(@PathVariable("deviceId") UUID deviceId);

  /** Contact relationship status response. */
  record ContactStatusResponse(String status, boolean mutualApproval) {}

  /** Device metadata response. */
  record DeviceInfoResponse(UUID deviceId, UUID userId, boolean active) {}
}
