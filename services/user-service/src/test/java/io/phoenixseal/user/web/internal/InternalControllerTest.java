package io.phoenixseal.user.web.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import io.phoenixseal.user.model.Block;
import io.phoenixseal.user.model.Contact;
import io.phoenixseal.user.model.ContactSettings;
import io.phoenixseal.user.model.Device;
import io.phoenixseal.user.model.User;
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

  @Test
  void getContactStatusIncludesTargetMutualApprovalSetting() {
    UUID targetUserId = UUID.randomUUID();
    when(contactRepository.getContactStatus(REQUESTER, targetUserId))
        .thenReturn(Mono.just("PENDING"));
    when(contactSettingsRepository.findById(targetUserId))
        .thenReturn(Mono.just(new ContactSettings(targetUserId, true)));

    StepVerifier.create(controller.getContactStatus(targetUserId, REQUESTER.toString()))
        .assertNext(
            response -> {
              assertThat(response.getBody()).isNotNull();
              assertThat(response.getBody().status()).isEqualTo("PENDING");
              assertThat(response.getBody().mutualApproval()).isTrue();
            })
        .verifyComplete();
  }

  @Test
  void checkBlockReportsWhetherBlockExists() {
    UUID blockedUserId = UUID.randomUUID();
    UUID otherBlocker = UUID.randomUUID();
    when(blockRepository.findBlock(REQUESTER, blockedUserId))
        .thenReturn(Mono.just(new Block(REQUESTER, blockedUserId)));

    StepVerifier.create(controller.checkBlock(blockedUserId, REQUESTER))
        .assertNext(
            response -> {
              assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
              assertThat(response.getBody()).isNotNull();
              assertThat(response.getBody().blocked()).isTrue();
            })
        .verifyComplete();

    StepVerifier.create(controller.checkBlock(blockedUserId, otherBlocker))
        .assertNext(
            response -> {
              assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
              assertThat(response.getBody()).isNotNull();
              assertThat(response.getBody().blocked()).isFalse();
            })
        .verifyComplete();
  }

  @Test
  void getUserProfileReturnsProfileOrNotFound() {
    UUID userId = UUID.randomUUID();
    UUID unknownUserId = UUID.randomUUID();
    User user = new User(userId, "alice", "Alice");
    user.setAvatarUrl("https://example.com/avatar.png");
    when(userRepository.findById(userId)).thenReturn(Mono.just(user));
    when(userRepository.findById(unknownUserId)).thenReturn(Mono.empty());

    StepVerifier.create(controller.getUserProfile(userId))
        .assertNext(
            response -> {
              assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
              assertThat(response.getBody()).isNotNull();
              assertThat(response.getBody().userId()).isEqualTo(userId);
              assertThat(response.getBody().displayName()).isEqualTo("Alice");
              assertThat(response.getBody().avatarUrl())
                  .isEqualTo("https://example.com/avatar.png");
            })
        .verifyComplete();

    StepVerifier.create(controller.getUserProfile(unknownUserId))
        .assertNext(response -> assertThat(response.getStatusCode().value()).isEqualTo(404))
        .verifyComplete();
  }
}
