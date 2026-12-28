package io.phoenixseal.user.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.phoenixseal.common.security.UserContext;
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
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@ExtendWith(MockitoExtension.class)
class IdentityControllerTest {
  private static final UUID OWNER = UUID.fromString("11111111-1111-1111-1111-111111111111");
  private static final UUID OTHER = UUID.fromString("22222222-2222-2222-2222-222222222222");
  private static final UUID DEVICE_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");

  @Mock private ContactRepository contacts;
  @Mock private ContactSettingsRepository settings;
  @Mock private BlockRepository blocks;
  @Mock private DeviceRepository devices;
  @Mock private UserRepository users;
  private IdentityController controller;

  @BeforeEach
  void setUp() {
    controller = new IdentityController(contacts, settings, blocks, devices, users);
    UserContext.set(OWNER.toString(), "correlation");
    // ensureUserExists touches the users repository on every insert path; default to "found"
    // so tests that do not care about user upserts are unaffected.
    lenient()
        .when(users.findById(any(UUID.class)))
        .thenReturn(Mono.just(new User(OWNER, "owner", null)));
    lenient()
        .when(users.save(any(User.class)))
        .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
    // registerDevice looks the device up first (upsert semantics); default to "not found".
    lenient()
        .when(devices.findById(any(UUID.class)))
        .thenReturn(Mono.empty());
  }

  @AfterEach
  void tearDown() {
    UserContext.clear();
  }

  @Test
  void addContactRejectsSelfAndDuplicate() {
    assertThat(
            controller.addContact(new IdentityController.ContactRequest(OWNER))
                .block()
                .getStatusCode()
                .value())
        .isEqualTo(400);
    when(contacts.findByUserIdAndContactUserId(OWNER, OTHER))
        .thenReturn(Mono.just(new Contact(OWNER, OTHER, "ACCEPTED")));
    when(settings.findById(OTHER)).thenReturn(Mono.empty());

    assertThat(
            controller.addContact(new IdentityController.ContactRequest(OTHER))
                .block()
                .getStatusCode()
                .value())
        .isEqualTo(409);
  }

  @Test
  void addContactUsesTargetApprovalSetting() {
    when(contacts.findByUserIdAndContactUserId(OWNER, OTHER)).thenReturn(Mono.empty());
    when(settings.findById(OTHER)).thenReturn(Mono.just(new ContactSettings(OTHER, true)));
    when(contacts.save(any(Contact.class)))
        .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

    var response = controller.addContact(new IdentityController.ContactRequest(OTHER)).block();

    assertThat(response.getStatusCode().value()).isEqualTo(201);
    assertThat(((IdentityController.ContactResponse) response.getBody()).status())
        .isEqualTo("PENDING");
  }

  @Test
  void listAndRemoveContacts() {
    Contact contact = new Contact(OWNER, OTHER, "ACCEPTED");
    contact.setId(9L);
    when(contacts.findByUserId(OWNER)).thenReturn(Flux.just(contact));
    when(users.findById(OTHER)).thenReturn(Mono.just(new User(OTHER, "bob", "Bob")));
    when(contacts.deleteByUsers(OWNER, OTHER)).thenReturn(Mono.just(1));

    var response = controller.listContacts().block();

    assertThat(response.getBody()).hasSize(1);
    assertThat(response.getBody().get(0).displayName()).isEqualTo("Bob");
    assertThat(controller.removeContact(OTHER).block().getStatusCode().value()).isEqualTo(204);
  }

  @Test
  void contactApprovalAndSettingsCoverExistingAndMissingRows() {
    Contact incoming = new Contact(OTHER, OWNER, "PENDING");
    when(contacts.findByUserIdAndContactUserId(OTHER, OWNER)).thenReturn(Mono.just(incoming));
    when(contacts.save(incoming)).thenReturn(Mono.just(incoming));
    assertThat(controller.acceptContact(OTHER).block().getStatusCode().value()).isEqualTo(200);
    assertThat(incoming.getStatus()).isEqualTo("ACCEPTED");

    when(contacts.findByUserIdAndContactUserId(OTHER, OWNER)).thenReturn(Mono.empty());
    assertThat(controller.declineContact(OTHER).block().getStatusCode().value()).isEqualTo(404);
    when(settings.findById(OWNER)).thenReturn(Mono.empty());
    assertThat(controller.getSettings().block().getBody().mutualApproval()).isFalse();
    when(settings.save(any(ContactSettings.class)))
        .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
    assertThat(controller.updateSettings(new IdentityController.ContactSettingsRequest(true))
        .block().getBody().mutualApproval()).isTrue();
  }

  @Test
  void blockLifecycleRejectsSelfAndDuplicate() {
    assertThat(
            controller.addBlock(new IdentityController.BlockRequest(OWNER))
                .block()
                .getStatusCode()
                .value())
        .isEqualTo(400);
    when(blocks.findBlock(OWNER, OTHER)).thenReturn(Mono.just(new Block(OWNER, OTHER)));
    when(blocks.save(any(Block.class)))
        .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
    assertThat(
            controller.addBlock(new IdentityController.BlockRequest(OTHER))
                .block()
                .getStatusCode()
                .value())
        .isEqualTo(409);
    when(blocks.findByUserId(OWNER)).thenReturn(Flux.just(new Block(OWNER, OTHER)));
    when(blocks.deleteBlock(OWNER, OTHER)).thenReturn(Mono.just(1));
    assertThat(controller.listBlocks().block().getBody()).hasSize(1);
    assertThat(controller.removeBlock(OTHER).block().getStatusCode().value()).isEqualTo(204);
  }

  @Test
  void registerListRemoveAndHeartbeatDevices() {
    when(devices.save(any(Device.class)))
        .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
    var registration = controller.registerDevice(new IdentityController.DeviceRequest(
        DEVICE_ID, "phone", "ANDROID", "push", "cHVibGlj"));
    assertThat(registration.block().getBody().deviceId()).isEqualTo(DEVICE_ID);

    Device device = new Device(DEVICE_ID, OWNER, "phone", "ANDROID");
    device.setLastSeenAt(Instant.now());
    when(devices.findByUserId(OWNER)).thenReturn(Flux.just(device));
    assertThat(controller.listDevices(DEVICE_ID).block().getBody().get(0).isCurrent()).isTrue();

    when(devices.findByDeviceId(DEVICE_ID)).thenReturn(Mono.empty());
    assertThat(controller.removeDevice(DEVICE_ID).block().getStatusCode().value()).isEqualTo(204);
    assertThat(controller.heartbeat(DEVICE_ID).block().getStatusCode().value()).isEqualTo(204);
    verify(devices, never()).updateLastSeenAt(any(), any(), any());
  }

  @Test
  void addContactAcceptsImmediatelyWhenTargetDoesNotRequireApproval() {
    when(contacts.findByUserIdAndContactUserId(OWNER, OTHER)).thenReturn(Mono.empty());
    when(settings.findById(OTHER)).thenReturn(Mono.just(new ContactSettings(OTHER, false)));
    when(contacts.save(any(Contact.class)))
        .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

    var response = controller.addContact(new IdentityController.ContactRequest(OTHER)).block();

    assertThat(response.getStatusCode().value()).isEqualTo(201);
    assertThat(((IdentityController.ContactResponse) response.getBody()).status())
        .isEqualTo("ACCEPTED");
  }

  @Test
  void addBlockCreatesBlockWhenNoneExists() {
    when(blocks.findBlock(OWNER, OTHER)).thenReturn(Mono.empty());
    when(blocks.save(any(Block.class)))
        .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

    var response = controller.addBlock(new IdentityController.BlockRequest(OTHER)).block();

    assertThat(response.getStatusCode().value()).isEqualTo(201);
    var body = (IdentityController.BlockResponse) response.getBody();
    assertThat(body.userId()).isEqualTo(OTHER);
    assertThat(body.blockedAt()).isNotNull();
  }

  @Test
  void registerDeviceGeneratesIdWhenRequestOmitsIt() {
    when(devices.save(any(Device.class)))
        .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

    var response =
        controller
            .registerDevice(
                new IdentityController.DeviceRequest(
                    null, "tablet", "IOS", "push", null))
            .block();

    assertThat(response.getStatusCode().value()).isEqualTo(201);
    assertThat(response.getBody().deviceId()).isNotNull();
  }

  @Test
  void registerDevicePersistsPushTokenAndPublicKeyForNewDevice() {
    when(devices.save(any(Device.class)))
        .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

    controller
        .registerDevice(
            new IdentityController.DeviceRequest(
                DEVICE_ID, "phone", "ANDROID", "push-token", "cHVibGlj"))
        .block();

    org.mockito.ArgumentCaptor<Device> captor =
        org.mockito.ArgumentCaptor.forClass(Device.class);
    verify(devices).save(captor.capture());
    assertThat(captor.getValue().getPushToken()).isEqualTo("push-token");
    assertThat(captor.getValue().getPublicKey()).isEqualTo("public".getBytes());
  }

  @Test
  void registerDeviceRejectsDeviceOwnedByAnotherUser() {
    Device existing = new Device(DEVICE_ID, OTHER, "phone", "ANDROID");
    when(devices.findById(DEVICE_ID)).thenReturn(Mono.just(existing));

    assertThatThrownBy(
            () ->
                controller
                    .registerDevice(
                        new IdentityController.DeviceRequest(
                            DEVICE_ID, "phone", "ANDROID", "push", null))
                    .block())
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("device belongs to another user");
  }

  @Test
  void registerDeviceUpdatesExistingDeviceFields() {
    Device existing = new Device(DEVICE_ID, OWNER, "old", "OLD");
    Instant originalCreatedAt = existing.getCreatedAt();
    when(devices.findById(DEVICE_ID)).thenReturn(Mono.just(existing));
    when(devices.save(any(Device.class)))
        .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

    var response =
        controller
            .registerDevice(
                new IdentityController.DeviceRequest(
                    DEVICE_ID, "new-name", "ANDROID", "new-push", "bmV3a2V5"))
            .block();

    assertThat(response.getStatusCode().value()).isEqualTo(201);
    assertThat(existing.getDeviceName()).isEqualTo("new-name");
    assertThat(existing.getPlatform()).isEqualTo("ANDROID");
    assertThat(existing.getPushToken()).isEqualTo("new-push");
    assertThat(existing.getPublicKey()).isEqualTo("newkey".getBytes());
    assertThat(existing.getCreatedAt()).isEqualTo(originalCreatedAt);
    assertThat(existing.getUpdatedAt()).isNotNull();
  }

  @Test
  void registerDeviceUpdateWithoutPublicKeyKeepsExistingKey() {
    Device existing = new Device(DEVICE_ID, OWNER, "old", "OLD");
    byte[] originalKey = "oldkey".getBytes();
    existing.setPublicKey(originalKey);
    when(devices.findById(DEVICE_ID)).thenReturn(Mono.just(existing));
    when(devices.save(any(Device.class)))
        .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

    controller
        .registerDevice(
            new IdentityController.DeviceRequest(
                DEVICE_ID, "new-name", "ANDROID", "new-push", null))
        .block();

    assertThat(existing.getPublicKey()).isEqualTo(originalKey);
  }

  @Test
  void ensureUserExistsSwallowsDuplicateInsertRace() {
    when(users.findById(OWNER)).thenReturn(Mono.empty());
    when(users.save(any(User.class)))
        .thenReturn(Mono.error(new DataIntegrityViolationException("duplicate key")));
    when(settings.findById(OWNER)).thenReturn(Mono.empty());
    when(settings.save(any(ContactSettings.class)))
        .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

    var response =
        controller
            .updateSettings(new IdentityController.ContactSettingsRequest(true))
            .block();

    assertThat(response.getStatusCode().value()).isEqualTo(200);
    assertThat(response.getBody().mutualApproval()).isTrue();
  }
}
