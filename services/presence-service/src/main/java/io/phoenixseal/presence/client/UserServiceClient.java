package io.phoenixseal.presence.client;

import io.phoenixseal.presence.client.dto.ContactStatus;
import io.phoenixseal.presence.client.dto.ContactStatusResponse;
import io.phoenixseal.presence.client.dto.ContactsListResponse;
import io.phoenixseal.presence.client.dto.DeviceInfo;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

/**
 * Client for calling internal user-service endpoints. These endpoints are not exposed publicly and
 * are used for service-to-service communication.
 */
@Component
public class UserServiceClient {

  private static final Logger log = LoggerFactory.getLogger(UserServiceClient.class);

  private final WebClient webClient;
  private final Duration timeout;

  /**
   * Creates the user-service client.
   *
   * @param baseUrl base URL of the user service
   * @param timeoutSeconds request timeout in seconds
   */
  public UserServiceClient(
      @Value("${user-service.base-url}") String baseUrl,
      @Value("${user-service.internal.timeout-seconds:5}") int timeoutSeconds) {
    this.timeout = Duration.ofSeconds(timeoutSeconds);
    this.webClient =
        WebClient.builder()
            .baseUrl(baseUrl)
            .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
            .build();
  }

  /**
   * Gets device info by device ID. Returns the device owner's user ID.
   *
   * @param deviceId the device ID
   * @param requesterUserId the user ID making the request (for audit)
   * @return DeviceInfo with deviceId and userId, or empty if not found
   */
  public Mono<DeviceInfo> getDevice(UUID deviceId, String requesterUserId) {
    String path = "/internal/devices/" + deviceId;
    log.debug("Calling user-service: GET {} (requester: {})", path, requesterUserId);

    return webClient
        .get()
        .uri(path)
        .header("X-Internal-Requester", requesterUserId)
        .retrieve()
        .onStatus(status -> status.value() == 404, response -> Mono.empty())
        .onStatus(
            status -> status.isError(),
            response ->
                response
                    .bodyToMono(String.class)
                    .flatMap(
                        body ->
                            Mono.error(
                                new UserServiceClientException(
                                    "User service error: "
                                        + response.statusCode()
                                        + " - "
                                        + body))))
        .bodyToMono(DeviceInfo.class)
        .timeout(timeout)
        .doOnError(e -> log.warn("Failed to get device {}: {}", deviceId, e.getMessage()));
  }

  /**
   * Gets contact status between the requester and a target user.
   *
   * @param targetUserId the target user ID
   * @param requesterUserId the requester's user ID
   * @return ContactStatus enum, or NOT_FOUND if no contact relationship exists
   */
  public Mono<ContactStatus> getContactStatus(UUID targetUserId, String requesterUserId) {
    String path = "/internal/contacts/" + targetUserId + "/status";
    log.debug("Calling user-service: GET {} (requester: {})", path, requesterUserId);

    return webClient
        .get()
        .uri(path)
        .header("X-Internal-Requester", requesterUserId)
        .exchangeToMono(
            response -> {
              if (response.statusCode().value() == 404) {
                return response.releaseBody().then(Mono.just(ContactStatus.NOT_FOUND));
              }
              if (response.statusCode().isError()) {
                return response
                    .bodyToMono(String.class)
                    .flatMap(
                        body ->
                            Mono.error(
                                new UserServiceClientException(
                                    "User service error: "
                                        + response.statusCode()
                                        + " - "
                                        + body)));
              }
              return response
                  .bodyToMono(ContactStatusResponse.class)
                  .map(body -> ContactStatus.valueOf(body.status()));
            })
        .timeout(timeout)
        .doOnError(
            e -> log.warn("Failed to get contact status for {}: {}", targetUserId, e.getMessage()));
  }

  /**
   * Gets list of ACCEPTED contact user IDs for the requester.
   *
   * @param requesterUserId the requester's user ID
   * @return list of accepted contact user IDs
   */
  public Mono<List<UUID>> getAcceptedContacts(String requesterUserId) {
    String path = "/internal/contacts";
    log.debug("Calling user-service: GET {} (requester: {})", path, requesterUserId);

    return webClient
        .get()
        .uri(path)
        .header("X-Internal-Requester", requesterUserId)
        .retrieve()
        .onStatus(
            status -> status.isError(),
            response ->
                response
                    .bodyToMono(String.class)
                    .flatMap(
                        body ->
                            Mono.error(
                                new UserServiceClientException(
                                    "User service error: "
                                        + response.statusCode()
                                        + " - "
                                        + body))))
        .bodyToMono(ContactsListResponse.class)
        .map(ContactsListResponse::contactUserIds)
        .timeout(timeout)
        .doOnError(
            e ->
                log.warn(
                    "Failed to get accepted contacts for {}: {}", requesterUserId, e.getMessage()));
  }

  /** Exception for user-service client errors. */
  public static class UserServiceClientException extends RuntimeException {
    /**
     * Creates the exception.
     *
     * @param message the detail message
     */
    public UserServiceClientException(String message) {
      super(message);
    }

    /**
     * Creates the exception with a cause.
     *
     * @param message the detail message
     * @param cause the underlying cause
     */
    public UserServiceClientException(String message, Throwable cause) {
      super(message, cause);
    }
  }
}
