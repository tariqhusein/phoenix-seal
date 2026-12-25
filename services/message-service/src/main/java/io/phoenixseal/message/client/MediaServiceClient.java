package io.phoenixseal.message.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.phoenixseal.common.web.RequestRejectedException;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Client for media-service's internal metadata endpoint. Used by the send path to verify that a
 * message's {@code mediaId} references a confirmed, registered attachment in the same
 * conversation before the message is stored.
 */
@Component
public class MediaServiceClient {

  private static final Logger log = LoggerFactory.getLogger(MediaServiceClient.class);
  private static final String INTERNAL_REQUESTER = "message-service";

  private final RestClient restClient;

  /**
   * Creates the client.
   *
   * @param baseUrl base URL of media-service
   */
  public MediaServiceClient(
      @Value("${phoenixseal.media-service.base-url:http://localhost:8090}") String baseUrl) {
    SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(10000);
    factory.setReadTimeout(10000);
    this.restClient = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
  }

  /**
   * Looks up confirmed media metadata by id.
   *
   * @param mediaId the media attachment id referenced by the message
   * @return confirmed metadata, or empty when the media does not exist or is unconfirmed
   */
  public Optional<MediaInfo> findConfirmedMedia(UUID mediaId) {
    try {
      MediaInfo info =
          restClient
              .get()
              .uri("/internal/media/{mediaId}", mediaId)
              .header("X-Internal-Requester", INTERNAL_REQUESTER)
              .retrieve()
              .onStatus(
                  HttpStatusCode::is4xxClientError,
                  (request, response) -> {
                    int status = response.getStatusCode().value();
                    if (status == 404) {
                      throw new MediaNotFound();
                    }
                    throw new RequestRejectedException(
                        503, "service-unavailable", "Media service is unavailable", null);
                  })
              .body(MediaInfo.class);
      return Optional.ofNullable(info);
    } catch (MediaNotFound e) {
      return Optional.empty();
    } catch (RestClientException e) {
      log.warn("Failed to resolve media {}: {}", mediaId, e.getMessage());
      throw new RequestRejectedException(
          503, "service-unavailable", "Media service is unavailable", null);
    }
  }

  /** Internal marker exception for a 404 media lookup. */
  private static final class MediaNotFound extends RuntimeException {}

  /** Confirmed media metadata returned by media-service's internal endpoint. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record MediaInfo(
      UUID mediaId, UUID conversationId, UUID uploaderId, long sizeBytes, String status) {}
}
