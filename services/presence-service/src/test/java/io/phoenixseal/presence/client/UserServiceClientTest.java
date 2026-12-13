package io.phoenixseal.presence.client;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import io.phoenixseal.presence.client.UserServiceClient.UserServiceClientException;
import io.phoenixseal.presence.client.dto.ContactStatus;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

class UserServiceClientTest {

  private static final String REQUESTER = "11111111-1111-1111-1111-111111111111";

  private HttpServer server;

  private UserServiceClient client;

  private volatile int responseStatus;

  private volatile String responseBody;

  @BeforeEach
  void setUp() throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/",
        exchange -> {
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
    client = new UserServiceClient("http://127.0.0.1:" + server.getAddress().getPort(), 5);
  }

  @AfterEach
  void tearDown() {
    server.stop(0);
  }

  @Test
  void getDeviceReturnsOwner() {
    UUID deviceId = UUID.randomUUID();
    UUID ownerId = UUID.randomUUID();
    respond(200, "{\"deviceId\":\"" + deviceId + "\",\"userId\":\"" + ownerId + "\"}");

    StepVerifier.create(client.getDevice(deviceId, REQUESTER))
        .assertNext(
            deviceInfo -> {
              assertThat(deviceInfo.deviceId()).isEqualTo(deviceId);
              assertThat(deviceInfo.userId()).isEqualTo(ownerId);
            })
        .verifyComplete();
  }

  @Test
  void getDeviceReturnsEmptyWhenUserServiceAnswersNotFound() {
    respond(404, "");

    StepVerifier.create(client.getDevice(UUID.randomUUID(), REQUESTER)).verifyComplete();
  }

  @Test
  void getDeviceFailsOnServerError() {
    respond(503, "user service is down");

    StepVerifier.create(client.getDevice(UUID.randomUUID(), REQUESTER))
        .expectErrorSatisfies(
            error -> {
              assertThat(error).isInstanceOf(UserServiceClientException.class);
              assertThat(error.getMessage()).contains("503").contains("user service is down");
            })
        .verify();
  }

  @Test
  void getContactStatusParsesEnvelope() {
    respond(200, "{\"status\":\"ACCEPTED\"}");

    StepVerifier.create(client.getContactStatus(UUID.randomUUID(), REQUESTER))
        .expectNext(ContactStatus.ACCEPTED)
        .verifyComplete();
  }

  @Test
  void getContactStatusMapsNotFoundToNotFoundStatus() {
    respond(404, "");

    StepVerifier.create(client.getContactStatus(UUID.randomUUID(), REQUESTER))
        .expectNext(ContactStatus.NOT_FOUND)
        .verifyComplete();
  }

  @Test
  void getContactStatusFailsOnServerError() {
    respond(500, "boom");

    StepVerifier.create(client.getContactStatus(UUID.randomUUID(), REQUESTER))
        .expectErrorSatisfies(
            error -> {
              assertThat(error).isInstanceOf(UserServiceClientException.class);
              assertThat(error.getMessage()).contains("boom");
            })
        .verify();
  }

  @Test
  void getAcceptedContactsReturnsIds() {
    UUID contactId = UUID.randomUUID();
    respond(200, "{\"contactUserIds\":[\"" + contactId + "\"]}");

    StepVerifier.create(client.getAcceptedContacts(REQUESTER))
        .expectNext(List.of(contactId))
        .verifyComplete();
  }

  @Test
  void getAcceptedContactsFailsOnServerError() {
    respond(500, "boom");

    StepVerifier.create(client.getAcceptedContacts(REQUESTER))
        .expectErrorSatisfies(
            error -> assertThat(error).isInstanceOf(UserServiceClientException.class))
        .verify();
  }

  @Test
  void exceptionKeepsItsCause() {
    RuntimeException cause = new RuntimeException("root");
    UserServiceClientException exception = new UserServiceClientException("wrapped", cause);

    assertThat(exception).hasMessage("wrapped").hasCause(cause);
  }

  private void respond(int status, String body) {
    this.responseStatus = status;
    this.responseBody = body;
  }
}
