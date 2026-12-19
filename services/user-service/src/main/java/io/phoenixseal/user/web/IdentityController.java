package io.phoenixseal.user.web;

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
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Persisted contact, block, and device lifecycle endpoints. */
@RestController
@RequestMapping("/api/v1")
public class IdentityController {
  private final ContactRepository contacts;
  private final ContactSettingsRepository settings;
  private final BlockRepository blocks;
  private final DeviceRepository devices;
  private final UserRepository users;

  public IdentityController(
      ContactRepository contacts,
      ContactSettingsRepository settings,
      BlockRepository blocks,
      DeviceRepository devices,
      UserRepository users) {
    this.contacts = contacts;
    this.settings = settings;
    this.blocks = blocks;
    this.devices = devices;
    this.users = users;
  }

  @PostMapping("/contacts")
  public Mono<ResponseEntity<?>> addContact(@RequestBody ContactRequest request) {
    return currentUser().flatMap(
        owner -> {
          if (owner.equals(request.userId())) {
            return Mono.just(error(HttpStatus.BAD_REQUEST, "SELF_CONTACT_NOT_ALLOWED"));
          }
          return contacts.findByUserIdAndContactUserId(owner, request.userId())
              .<ResponseEntity<?>>flatMap(existing -> Mono.just(
                  error(HttpStatus.CONFLICT, "CONTACT_ALREADY_EXISTS")))
              .switchIfEmpty(settings.findById(request.userId())
                  .defaultIfEmpty(new ContactSettings(request.userId(), false))
                  .flatMap(targetSettings -> {
                    String status = targetSettings.isMutualApproval() ? "PENDING" : "ACCEPTED";
                    return contacts.save(new Contact(owner, request.userId(), status))
                        .map(contact -> ResponseEntity.status(HttpStatus.CREATED).body(
                            new ContactResponse(contact.getId(), contact.getContactUserId(),
                                status, contact.getCreatedAt())));
                  }));
        });
  }

  @GetMapping("/contacts")
  public Mono<ResponseEntity<List<ContactResponse>>> listContacts() {
    return currentUser().flatMap(owner -> contacts.findByUserId(owner)
        .flatMap(contact -> users.findById(contact.getContactUserId())
            .defaultIfEmpty(new User())
            .map(user -> new ContactResponse(contact.getId(), contact.getContactUserId(),
                contact.getStatus(), contact.getCreatedAt(), user.getDisplayName(),
                user.getAvatarUrl())))
        .collectList()
        .map(ResponseEntity::ok));
  }

  @DeleteMapping("/contacts/{userId}")
  public Mono<ResponseEntity<Void>> removeContact(@PathVariable UUID userId) {
    return currentUser().flatMap(owner -> contacts.deleteByUsers(owner, userId)
        .thenReturn(ResponseEntity.noContent().build()));
  }

  @PostMapping("/contacts/{userId}/accept")
  public Mono<ResponseEntity<?>> acceptContact(@PathVariable UUID userId) {
    return updateContactStatus(userId, "ACCEPTED");
  }

  @PostMapping("/contacts/{userId}/decline")
  public Mono<ResponseEntity<?>> declineContact(@PathVariable UUID userId) {
    return updateContactStatus(userId, "DECLINED");
  }

  @GetMapping("/me/contact-settings")
  public Mono<ResponseEntity<ContactSettingsResponse>> getSettings() {
    return currentUser().flatMap(owner -> settings.findById(owner)
        .defaultIfEmpty(new ContactSettings(owner, false))
        .map(value -> ResponseEntity.ok(
            new ContactSettingsResponse(value.isMutualApproval()))));
  }

  @PatchMapping("/me/contact-settings")
  public Mono<ResponseEntity<ContactSettingsResponse>> updateSettings(
      @RequestBody ContactSettingsRequest request) {
    return currentUser().flatMap(owner -> {
      ContactSettings value = new ContactSettings(owner, request.mutualApproval());
      return settings.save(value).map(saved -> ResponseEntity.ok(
          new ContactSettingsResponse(saved.isMutualApproval())));
    });
  }

  @PostMapping("/blocks")
  public Mono<ResponseEntity<?>> addBlock(@RequestBody BlockRequest request) {
    return currentUser().flatMap(owner -> {
      if (owner.equals(request.userId())) {
        return Mono.just(error(HttpStatus.BAD_REQUEST, "SELF_BLOCK_NOT_ALLOWED"));
      }
      return blocks.findBlock(owner, request.userId())
          .<ResponseEntity<?>>map(existing -> error(HttpStatus.CONFLICT, "BLOCK_ALREADY_EXISTS"))
          .switchIfEmpty(blocks.save(new Block(owner, request.userId()))
              .map(block -> ResponseEntity.status(HttpStatus.CREATED).body(
                  new BlockResponse(block.getBlockedUserId(), block.getBlockedAt()))));
    });
  }

  @GetMapping("/blocks")
  public Mono<ResponseEntity<List<BlockResponse>>> listBlocks() {
    return currentUser().flatMap(owner -> blocks.findByUserId(owner)
        .map(block -> new BlockResponse(block.getBlockedUserId(), block.getBlockedAt()))
        .collectList().map(ResponseEntity::ok));
  }

  @DeleteMapping("/blocks/{userId}")
  public Mono<ResponseEntity<Void>> removeBlock(@PathVariable UUID userId) {
    return currentUser().flatMap(owner -> blocks.deleteBlock(owner, userId)
        .thenReturn(ResponseEntity.noContent().build()));
  }

  @PostMapping("/devices")
  public Mono<ResponseEntity<DeviceResponse>> registerDevice(@RequestBody DeviceRequest request) {
    return currentUser().flatMap(owner -> {
      UUID deviceId = request.deviceId() == null ? UUID.randomUUID() : request.deviceId();
      Device device = new Device(deviceId, owner, request.deviceName(), request.platform());
      device.setPushToken(request.pushToken());
      if (request.publicKey() != null) {
        device.setPublicKey(Base64.getDecoder().decode(request.publicKey()));
      }
      return devices.save(device).map(saved -> ResponseEntity.status(HttpStatus.CREATED)
          .body(deviceResponse(saved, false)));
    });
  }

  @GetMapping("/devices")
  public Mono<ResponseEntity<List<DeviceResponse>>> listDevices(
      @RequestHeader(value = "X-Device-Id", required = false) UUID currentDevice) {
    return currentUser().flatMap(owner -> devices.findByUserId(owner)
        .map(device -> deviceResponse(device, device.getDeviceId().equals(currentDevice)))
        .collectList().map(ResponseEntity::ok));
  }

  @DeleteMapping("/devices/{deviceId}")
  public Mono<ResponseEntity<Void>> removeDevice(@PathVariable UUID deviceId) {
    return currentUser().flatMap(owner -> devices.findByDeviceId(deviceId)
        .filter(device -> owner.equals(device.getUserId()))
        .flatMap(device -> devices.findPrimaryByUserId(owner)
            .flatMap(primary -> primary.getDeviceId().equals(deviceId)
                ? devices.deleteAll(devices.findByUserId(owner))
                : devices.deleteById(deviceId)))
        .thenReturn(ResponseEntity.noContent().build()));
  }

  @PutMapping("/devices/{deviceId}/heartbeat")
  public Mono<ResponseEntity<Void>> heartbeat(@PathVariable UUID deviceId) {
    Instant now = Instant.now();
    return currentUser().flatMap(owner -> devices.findByDeviceId(deviceId)
        .filter(device -> owner.equals(device.getUserId()))
        .flatMap(device -> devices.updateLastSeenAt(deviceId, now, now))
        .thenReturn(ResponseEntity.noContent().build()));
  }

  private Mono<UUID> currentUser() {
    try {
      return Mono.justOrEmpty(UserContext.getUserId()).map(UUID::fromString);
    } catch (IllegalArgumentException ex) {
      return Mono.empty();
    }
  }

  private Mono<ResponseEntity<?>> updateContactStatus(UUID otherUser, String status) {
    return currentUser().flatMap(owner -> contacts.findByUserIdAndContactUserId(otherUser, owner)
        .flatMap(contact -> {
          contact.setStatus(status);
          contact.setUpdatedAt(Instant.now());
          return contacts.save(contact);
        })
        .map(contact -> (ResponseEntity<?>) ResponseEntity.ok(
            new ContactResponse(contact.getId(), otherUser, status, contact.getCreatedAt())))
        .defaultIfEmpty(ResponseEntity.notFound().build()));
  }

  private static DeviceResponse deviceResponse(Device device, boolean current) {
    return new DeviceResponse(device.getDeviceId(), device.getPlatform(),
        device.getLastSeenAt(), current);
  }

  private static ResponseEntity<?> error(HttpStatus status, String code) {
    return ResponseEntity.status(status).body(new ErrorResponse(code));
  }

  public record ContactRequest(UUID userId) {}
  public record BlockRequest(UUID userId) {}
  public record ContactSettingsRequest(boolean mutualApproval) {}
  public record DeviceRequest(UUID deviceId, String deviceName, String platform,
                              String pushToken, String publicKey) {}
  public record ContactResponse(Long contactId, UUID userId, String status, Instant addedAt,
                                String displayName, String avatarUrl) {
    ContactResponse(Long id, UUID userId, String status, Instant addedAt) {
      this(id, userId, status, addedAt, null, null);
    }
  }
  public record ContactSettingsResponse(boolean mutualApproval) {}
  public record BlockResponse(UUID userId, Instant blockedAt) {}
  public record DeviceResponse(UUID deviceId, String platform, Instant lastSeenAt, boolean isCurrent) {}
  public record ErrorResponse(String code) {}
}
