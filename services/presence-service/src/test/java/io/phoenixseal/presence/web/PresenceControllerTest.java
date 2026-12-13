package io.phoenixseal.presence.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.phoenixseal.common.security.UserContext;
import io.phoenixseal.presence.service.HeartbeatService;
import io.phoenixseal.presence.service.PresenceQueryService;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

@ExtendWith(MockitoExtension.class)
class PresenceControllerTest {

  private static final String REQUESTER = "11111111-1111-1111-1111-111111111111";

  @Mock HeartbeatService heartbeatService;

  @Mock PresenceQueryService queryService;

  PresenceController controller;

  UUID targetUserId;

  @BeforeEach
  void setUp() {
    controller = new PresenceController(heartbeatService, queryService);
    targetUserId = UUID.randomUUID();
    UserContext.set(REQUESTER, "correlation-id-123456");
  }

  @AfterEach
  void tearDown() {
    UserContext.clear();
  }

  @Test
  void heartbeatReturnsNoContentOnSuccess() {
    UUID deviceId = UUID.randomUUID();
    HeartbeatRequest request = new HeartbeatRequest(Optional.empty());
    when(heartbeatService.processHeartbeat(
            eq(deviceId), any(HeartbeatRequest.class), eq(REQUESTER)))
        .thenReturn(Mono.empty());

    StepVerifier.create(controller.heartbeat(deviceId, request))
        .assertNext(
            response -> assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT))
        .verifyComplete();
  }

  @Test
  void heartbeatReturnsUnauthorizedWithoutUserContext() {
    UserContext.clear();
    HeartbeatRequest request = new HeartbeatRequest(Optional.empty());

    StepVerifier.create(controller.heartbeat(UUID.randomUUID(), request))
        .assertNext(
            response -> assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED))
        .verifyComplete();

    verifyNoInteractions(heartbeatService);
  }

  @Test
  void heartbeatMapsInvalidTtlToBadRequest() {
    UUID deviceId = UUID.randomUUID();
    HeartbeatRequest request = new HeartbeatRequest(Optional.of(999));
    when(heartbeatService.processHeartbeat(
            eq(deviceId), any(HeartbeatRequest.class), eq(REQUESTER)))
        .thenReturn(Mono.error(new HeartbeatService.InvalidTtlException("too long")));

    StepVerifier.create(controller.heartbeat(deviceId, request))
        .assertNext(
            response -> {
              assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
              assertThat(response.getHeaders().getFirst("X-Error-Code")).isEqualTo("INVALID_TTL");
            })
        .verifyComplete();
  }

  @Test
  void heartbeatMapsNotDeviceOwnerToForbidden() {
    UUID deviceId = UUID.randomUUID();
    HeartbeatRequest request = new HeartbeatRequest(Optional.empty());
    when(heartbeatService.processHeartbeat(
            eq(deviceId), any(HeartbeatRequest.class), eq(REQUESTER)))
        .thenReturn(Mono.error(new HeartbeatService.NotDeviceOwnerException("not yours")));

    StepVerifier.create(controller.heartbeat(deviceId, request))
        .assertNext(
            response -> {
              assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
              assertThat(response.getHeaders().getFirst("X-Error-Code"))
                  .isEqualTo("NOT_DEVICE_OWNER");
            })
        .verifyComplete();
  }

  @Test
  void heartbeatMapsUnknownDeviceToNotFound() {
    UUID deviceId = UUID.randomUUID();
    HeartbeatRequest request = new HeartbeatRequest(Optional.empty());
    when(heartbeatService.processHeartbeat(
            eq(deviceId), any(HeartbeatRequest.class), eq(REQUESTER)))
        .thenReturn(Mono.error(new HeartbeatService.DeviceNotFoundException("missing")));

    StepVerifier.create(controller.heartbeat(deviceId, request))
        .assertNext(
            response -> {
              assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
              assertThat(response.getHeaders().getFirst("X-Error-Code"))
                  .isEqualTo("DEVICE_NOT_FOUND");
            })
        .verifyComplete();
  }

  @Test
  void getUserPresenceReturnsBody() {
    PresenceResponse presence = PresenceResponse.online(targetUserId);
    when(queryService.getUserPresence(targetUserId, REQUESTER)).thenReturn(Mono.just(presence));

    StepVerifier.create(controller.getUserPresence(targetUserId))
        .assertNext(
            response -> {
              assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
              assertThat(response.getBody()).isEqualTo(presence);
            })
        .verifyComplete();
  }

  @Test
  void getUserPresenceReturnsNotFoundWhenNotVisible() {
    when(queryService.getUserPresence(targetUserId, REQUESTER)).thenReturn(Mono.empty());

    StepVerifier.create(controller.getUserPresence(targetUserId))
        .assertNext(
            response -> assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND))
        .verifyComplete();
  }

  @Test
  void getUserPresenceReturnsUnauthorizedWithoutUserContext() {
    UserContext.clear();

    StepVerifier.create(controller.getUserPresence(targetUserId))
        .assertNext(
            response -> assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED))
        .verifyComplete();

    verifyNoInteractions(queryService);
  }

  @Test
  void getContactsPresenceUsesDefaults() {
    ContactsPresenceResponse body = new ContactsPresenceResponse(List.of(), 0, 50, 0, 0, false);
    when(queryService.getContactsPresence(REQUESTER, 0, 50)).thenReturn(Mono.just(body));

    StepVerifier.create(controller.getContactsPresence(0, 50))
        .assertNext(
            response -> {
              assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
              assertThat(response.getBody()).isEqualTo(body);
            })
        .verifyComplete();
  }

  @Test
  void getContactsPresenceClampsInvalidPagination() {
    ContactsPresenceResponse body = new ContactsPresenceResponse(List.of(), 0, 200, 0, 0, false);
    when(queryService.getContactsPresence(eq(REQUESTER), eq(0), eq(200)))
        .thenReturn(Mono.just(body));

    StepVerifier.create(controller.getContactsPresence(-3, 999))
        .assertNext(response -> assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK))
        .verifyComplete();

    verify(queryService).getContactsPresence(REQUESTER, 0, 200);
  }

  @Test
  void getContactsPresenceReplacesNonPositiveSize() {
    ContactsPresenceResponse body = new ContactsPresenceResponse(List.of(), 0, 50, 0, 0, false);
    when(queryService.getContactsPresence(eq(REQUESTER), anyInt(), eq(50)))
        .thenReturn(Mono.just(body));

    StepVerifier.create(controller.getContactsPresence(0, 0))
        .assertNext(response -> assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK))
        .verifyComplete();

    verify(queryService).getContactsPresence(REQUESTER, 0, 50);
  }

  @Test
  void getContactsPresenceReturnsUnauthorizedWithoutUserContext() {
    UserContext.clear();

    StepVerifier.create(controller.getContactsPresence(0, 50))
        .assertNext(
            response -> assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED))
        .verifyComplete();

    verifyNoInteractions(queryService);
  }

  @Test
  void heartbeatResponseIsEmptyEntity() {
    UUID deviceId = UUID.randomUUID();
    when(heartbeatService.processHeartbeat(
            eq(deviceId), any(HeartbeatRequest.class), eq(REQUESTER)))
        .thenReturn(Mono.empty());

    Mono<ResponseEntity<Void>> result =
        controller.heartbeat(deviceId, new HeartbeatRequest(Optional.of(30)));

    StepVerifier.create(result)
        .assertNext(response -> assertThat(response.getBody()).isNull())
        .verifyComplete();
  }
}
