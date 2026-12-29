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

class UserServiceClientTest {

  private HttpServer server;

  private UserServiceClient client;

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
    client = new UserServiceClient("http://127.0.0.1:" + server.getAddress().getPort());
  }

  @AfterEach
  void tearDown() {
    server.stop(0);
  }

  @Test
  void findDeviceOwnerReturnsOwnerAndSendsRequesterHeader() {
    UUID deviceId = UUID.randomUUID();
    UUID ownerId = UUID.randomUUID();
    respond(200, "{\"deviceId\":\"" + deviceId + "\",\"userId\":\"" + ownerId + "\"}");

    Optional<UUID> owner = client.findDeviceOwner(deviceId);

    assertThat(owner).contains(ownerId);
    assertThat(capturedMethod.get()).isEqualTo("GET");
    assertThat(capturedPath.get()).isEqualTo("/internal/devices/" + deviceId);
    assertThat(capturedRequester.get()).isEqualTo("message-service");
  }

  @Test
  void findDeviceOwnerReturnsEmptyWhenDeviceNotFound() {
    respond(404, "");

    Optional<UUID> owner = client.findDeviceOwner(UUID.randomUUID());

    assertThat(owner).isEmpty();
  }

  @Test
  void findDeviceOwnerReturnsEmptyOnOtherClientErrorWithEmptyBody() {
    respond(400, "");

    Optional<UUID> owner = client.findDeviceOwner(UUID.randomUUID());

    assertThat(owner).isEmpty();
  }

  @Test
  void findDeviceOwnerReturnsEmptyWhenUserIdMissing() {
    UUID deviceId = UUID.randomUUID();
    respond(200, "{\"deviceId\":\"" + deviceId + "\"}");

    Optional<UUID> owner = client.findDeviceOwner(deviceId);

    assertThat(owner).isEmpty();
  }

  @Test
  void getContactStatusParsesJsonStatusAndSendsRequesterHeader() {
    UUID requester = UUID.randomUUID();
    UUID target = UUID.randomUUID();
    respond(200, "{\"status\":\"ACCEPTED\",\"mutualApproval\":false}");

    Optional<String> status = client.getContactStatus(requester, target);

    assertThat(status).contains("ACCEPTED");
    assertThat(capturedMethod.get()).isEqualTo("GET");
    assertThat(capturedPath.get()).isEqualTo("/internal/contacts/" + target + "/status");
    assertThat(capturedRequester.get()).isEqualTo(requester.toString());
  }

  @Test
  void getContactStatusReturnsBlockedWhenBodySaysBlocked() {
    UUID requester = UUID.randomUUID();
    UUID target = UUID.randomUUID();
    respond(200, "{\"status\":\"BLOCKED\",\"mutualApproval\":false}");

    assertThat(client.getContactStatus(requester, target)).contains("BLOCKED");
  }

  @Test
  void getContactStatusMapsServerErrorToServiceUnavailable() {
    respond(503, "user service is down");

    assertThatThrownBy(() -> client.getContactStatus(UUID.randomUUID(), UUID.randomUUID()))
        .isInstanceOfSatisfying(
            RequestRejectedException.class,
            rejected -> {
              assertThat(rejected.getStatus()).isEqualTo(503);
              assertThat(rejected.getCode()).isEqualTo("service-unavailable");
            });
  }

  @Test
  void findDeviceOwnerMapsServerErrorToServiceUnavailable() {
    respond(503, "user service is down");

    UUID deviceId = UUID.randomUUID();
    assertThatThrownBy(() -> client.findDeviceOwner(deviceId))
        .isInstanceOfSatisfying(
            RequestRejectedException.class,
            rejected -> {
              assertThat(rejected.getStatus()).isEqualTo(503);
              assertThat(rejected.getCode()).isEqualTo("service-unavailable");
              assertThat(rejected.getDetail()).isEqualTo("User service is unavailable");
            });
  }

  private void respond(int status, String body) {
    this.responseStatus = status;
    this.responseBody = body;
  }
}
