package io.phoenixseal.message.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.phoenixseal.common.web.RequestRejectedException;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Client for internal user-service endpoints. Used to resolve device ownership so receipt status
 * derivation can group device receipts by their owning recipient. Also used to check contact status
 * for block relationships.
 */
@Component
public class UserServiceClient {

  private static final Logger log = LoggerFactory.getLogger(UserServiceClient.class);
  private static final String INTERNAL_REQUESTER = "message-service";

  private final RestClient restClient;

  /**
   * Creates the client.
   *
   * @param baseUrl base URL of user-service
   */
  public UserServiceClient(
      @Value("${phoenixseal.user-service.base-url:http://localhost:8082}") String baseUrl) {
    this.restClient = RestClient.builder().baseUrl(baseUrl).build();
  }

  /**
   * Resolves the owning user of a device via user-service's internal device endpoint.
   *
   * @param deviceId the device id
   * @return the owning user id, or empty when the device is unknown
   */
  public Optional<UUID> findDeviceOwner(UUID deviceId) {
    try {
      DeviceInfo info =
          restClient
              .get()
              .uri("/internal/devices/{deviceId}", deviceId)
              .header("X-Internal-Requester", INTERNAL_REQUESTER)
              .retrieve()
              .onStatus(
                  HttpStatusCode::is4xxClientError,
                  (request, response) -> {
                    if (response.getStatusCode().value() == 404) {
                      throw new DeviceNotFound();
                    }
                  })
              .body(DeviceInfo.class);
      if (info == null || info.userId() == null) {
        return Optional.empty();
      }
      return Optional.of(info.userId());
    } catch (DeviceNotFound e) {
      return Optional.empty();
    } catch (RestClientException e) {
      log.warn("Failed to resolve owner for device {}: {}", deviceId, e.getMessage());
      throw new RequestRejectedException(
          503, "service-unavailable", "User service is unavailable", null);
    }
  }

  /**
   * Resolves the contact status between two users. Returns the status from the requester's
   * perspective: PENDING, ACCEPTED, BLOCKED, or NOT_FOUND.
   *
   * @param requesterUserId the requester's user ID
   * @param targetUserId the target user ID
   * @return the contact status, or empty when user-service returns no body
   */
  public Optional<String> getContactStatus(UUID requesterUserId, UUID targetUserId) {
    try {
      ContactStatusResponse body =
          restClient
              .get()
              .uri("/internal/contacts/{targetUserId}/status", targetUserId)
              .header("X-Internal-Requester", requesterUserId.toString())
              .retrieve()
              .body(ContactStatusResponse.class);
      return Optional.ofNullable(body).map(ContactStatusResponse::status);
    } catch (RestClientException e) {
      log.warn(
          "Failed to resolve contact status for {} -> {}: {}",
          requesterUserId,
          targetUserId,
          e.getMessage());
      throw new RequestRejectedException(
          503, "service-unavailable", "User service is unavailable", null);
    }
  }

  /** Internal marker exception for a 404 device lookup. */
  private static final class DeviceNotFound extends RuntimeException {}

  /** Device ownership response from user-service's internal endpoint. */
  public record DeviceInfo(UUID deviceId, UUID userId) {}

  /** Contact status response from user-service's internal endpoint. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record ContactStatusResponse(String status, boolean mutualApproval) {}
}
