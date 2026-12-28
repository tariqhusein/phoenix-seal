package io.phoenixseal.user.web.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import io.phoenixseal.user.model.Contact;
import io.phoenixseal.user.model.Device;
import io.phoenixseal.user.repository.BlockRepository;
import io.phoenixseal.user.repository.ContactRepository;
import io.phoenixseal.user.repository.ContactSettingsRepository;
import io.phoenixseal.user.repository.DeviceRepository;
import io.phoenixseal.user.repository.UserRepository;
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

  @Mock ContactSettingsRepository contactSettingsRepository;

  @Mock BlockRepository blockRepository;

  @Mock UserRepository userRepository;

  InternalController controller;

  @BeforeEach
  void setUp() {
    lenient().when(blockRepository.findBlock(any(), any())).thenReturn(Mono.empty());
    controller =
        new InternalController(
            deviceRepository,
            contactRepository,
            contactSettingsRepository,
            blockRepository,
            userRepository);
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
    when(contactSettingsRepository.findById(targetUserId)).thenReturn(Mono.empty());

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
  void getContactStatusReturnsBlockedWhenRequesterBlockedTarget() {
    UUID targetUserId = UUID.randomUUID();
    when(blockRepository.findBlock(REQUESTER, targetUserId))
        .thenReturn(Mono.just(new io.phoenixseal.user.model.Block(REQUESTER, targetUserId)));

    StepVerifier.create(controller.getContactStatus(targetUserId, REQUESTER.toString()))
        .assertNext(
            response -> {
              assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
              assertThat(response.getBody()).isNotNull();
              assertThat(response.getBody().status()).isEqualTo("BLOCKED");
              assertThat(response.getBody().mutualApproval()).isFalse();
            })
        .verifyComplete();
  }

  @Test
  void getContactStatusReturnsBlockedWhenTargetBlockedRequester() {
    UUID targetUserId = UUID.randomUUID();
    when(blockRepository.findBlock(targetUserId, REQUESTER))
        .thenReturn(Mono.just(new io.phoenixseal.user.model.Block(targetUserId, REQUESTER)));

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
