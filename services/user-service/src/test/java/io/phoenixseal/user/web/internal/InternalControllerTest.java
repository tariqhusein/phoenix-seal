package io.phoenixseal.user.web.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import io.phoenixseal.user.model.Contact;
import io.phoenixseal.user.model.Device;
import io.phoenixseal.user.repository.ContactRepository;
import io.phoenixseal.user.repository.DeviceRepository;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

@ExtendWith(MockitoExtension.class)
class InternalControllerTest {

  private static final UUID REQUESTER = UUID.fromString("11111111-1111-1111-1111-111111111111");

  @Mock DeviceRepository deviceRepository;

  @Mock ContactRepository contactRepository;

  InternalController controller;

  @BeforeEach
  void setUp() {
    controller = new InternalController(deviceRepository, contactRepository);
  }

  @Test
  void getDeviceReturnsOwner() {
    UUID deviceId = UUID.randomUUID();
    Device device = new Device(deviceId, REQUESTER, "phone", "android");
    when(deviceRepository.findByDeviceId(deviceId)).thenReturn(Mono.just(device));

    StepVerifier.create(controller.getDevice(deviceId, REQUESTER.toString()))
        .assertNext(
            response -> {
              assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
              assertThat(response.getBody()).isNotNull();
              assertThat(response.getBody().deviceId()).isEqualTo(deviceId);
              assertThat(response.getBody().userId()).isEqualTo(REQUESTER);
            })
        .verifyComplete();
  }

  @Test
  void getDeviceReturnsNotFoundForUnknownDevice() {
    UUID deviceId = UUID.randomUUID();
    when(deviceRepository.findByDeviceId(deviceId)).thenReturn(Mono.empty());

    StepVerifier.create(controller.getDevice(deviceId, REQUESTER.toString()))
        .assertNext(response -> assertThat(response.getStatusCode().value()).isEqualTo(404))
        .verifyComplete();
  }

  @Test
  void getContactStatusReturnsStoredStatus() {
    UUID targetUserId = UUID.randomUUID();
    when(contactRepository.getContactStatus(REQUESTER, targetUserId))
        .thenReturn(Mono.just("BLOCKED"));

    StepVerifier.create(controller.getContactStatus(targetUserId, REQUESTER.toString()))
        .assertNext(
            response -> {
              assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
              assertThat(response.getBody()).isNotNull();
              assertThat(response.getBody().status()).isEqualTo("BLOCKED");
            })
        .verifyComplete();
  }

  @Test
  void getContactStatusReturnsNotFoundStatusWhenNoRelationshipExists() {
    UUID targetUserId = UUID.randomUUID();
    when(contactRepository.getContactStatus(REQUESTER, targetUserId)).thenReturn(Mono.empty());

    StepVerifier.create(controller.getContactStatus(targetUserId, REQUESTER.toString()))
        .assertNext(
            response -> {
              assertThat(response.getBody()).isNotNull();
              assertThat(response.getBody().status()).isEqualTo("NOT_FOUND");
            })
        .verifyComplete();
  }

  @Test
  void getAcceptedContactsReturnsContactIds() {
    UUID contactUserId = UUID.randomUUID();
    Contact contact = new Contact(REQUESTER, contactUserId, "ACCEPTED");
    when(contactRepository.findAcceptedContacts(REQUESTER)).thenReturn(Flux.just(contact));

    StepVerifier.create(controller.getAcceptedContacts(REQUESTER.toString()))
        .assertNext(
            response -> {
              assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
              assertThat(response.getBody()).isNotNull();
              assertThat(response.getBody().contactUserIds()).containsExactly(contactUserId);
            })
        .verifyComplete();
  }
}
