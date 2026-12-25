package io.phoenixseal.message.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import io.phoenixseal.common.web.RequestRejectedException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MediaServiceClientTest {

  private HttpServer server;
  private MediaServiceClient client;
  private volatile int responseStatus;
  private volatile String responseBody;
  private final AtomicReference<String> capturedMethod = new AtomicReference<>();
  private final AtomicReference<String> capturedPath = new AtomicReference<>();
  private final AtomicReference<String> capturedRequester = new AtomicReference<>();

  @BeforeEach
  void setUp() throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          capturedMethod.set(exchange.getRequestMethod());
          capturedPath.set(exchange.getRequestURI().getPath());
          capturedRequester.set(exchange.getRequestHeaders().getFirst("X-Internal-Requester"));
          byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          if (bytes.length == 0) {
            exchange.sendResponseHeaders(responseStatus, -1);
          } else {
            exchange.sendResponseHeaders(responseStatus, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
              out.write(bytes);
            }
          }
          exchange.close();
        });
    server.start();
    client = new MediaServiceClient("http://127.0.0.1:" + server.getAddress().getPort());
  }

  @AfterEach
  void tearDown() {
    server.stop(0);
  }

  @Test
  void findConfirmedMediaReturnsMetadataAndSendsRequesterHeader() {
    UUID mediaId = UUID.randomUUID();
    UUID conversationId = UUID.randomUUID();
    UUID uploaderId = UUID.randomUUID();
    respond(
        200,
        "{\"mediaId\":\""
            + mediaId
            + "\",\"conversationId\":\""
            + conversationId
            + "\",\"uploaderId\":\""
            + uploaderId
            + "\",\"sizeBytes\":2048,\"status\":\"CONFIRMED\"}");

    Optional<MediaServiceClient.MediaInfo> media = client.findConfirmedMedia(mediaId);

    assertThat(media).isPresent();
    assertThat(media.get().mediaId()).isEqualTo(mediaId);
    assertThat(media.get().conversationId()).isEqualTo(conversationId);
    assertThat(media.get().uploaderId()).isEqualTo(uploaderId);
    assertThat(media.get().sizeBytes()).isEqualTo(2048L);
    assertThat(media.get().status()).isEqualTo("CONFIRMED");
    assertThat(capturedMethod.get()).isEqualTo("GET");
    assertThat(capturedPath.get()).isEqualTo("/internal/media/" + mediaId);
    assertThat(capturedRequester.get()).isEqualTo("message-service");
  }

  @Test
  void findConfirmedMediaReturnsEmptyWhenNotFound() {
    respond(404, "");

    Optional<MediaServiceClient.MediaInfo> media = client.findConfirmedMedia(UUID.randomUUID());

    assertThat(media).isEmpty();
  }

  @Test
  void findConfirmedMediaMapsServerErrorToServiceUnavailable() {
    respond(503, "media service is down");

    UUID mediaId = UUID.randomUUID();
    assertThatThrownBy(() -> client.findConfirmedMedia(mediaId))
        .isInstanceOfSatisfying(
            RequestRejectedException.class,
            rejected -> {
              assertThat(rejected.getStatus()).isEqualTo(503);
              assertThat(rejected.getCode()).isEqualTo("service-unavailable");
              assertThat(rejected.getDetail()).isEqualTo("Media service is unavailable");
            });
  }

  @Test
  void findConfirmedMediaMapsConnectionFailureToServiceUnavailable() {
    server.stop(0);

    assertThatThrownBy(() -> client.findConfirmedMedia(UUID.randomUUID()))
        .isInstanceOfSatisfying(
            RequestRejectedException.class,
            rejected -> {
              assertThat(rejected.getStatus()).isEqualTo(503);
              assertThat(rejected.getCode()).isEqualTo("service-unavailable");
            });
  }

  private void respond(int status, String body) {
    this.responseStatus = status;
    this.responseBody = body;
  }
}
