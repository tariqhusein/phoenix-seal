package io.phoenixseal.user.web.internal;

import io.phoenixseal.user.model.Contact;
import io.phoenixseal.user.repository.ContactRepository;
import io.phoenixseal.user.repository.DeviceRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

/**
 * Internal endpoints for service-to-service communication. These endpoints are not exposed publicly
 * and require the X-Internal-Requester header.
 */
@RestController
@RequestMapping("/internal")
@Tag(name = "Internal", description = "Internal endpoints for service-to-service communication")
public class InternalController {

  private final DeviceRepository deviceRepository;
  private final ContactRepository contactRepository;

  /**
   * Creates the internal controller.
   *
   * @param deviceRepository repository for devices
   * @param contactRepository repository for contacts
   */
  public InternalController(
      DeviceRepository deviceRepository, ContactRepository contactRepository) {
    this.deviceRepository = deviceRepository;
    this.contactRepository = contactRepository;
  }

  /**
   * Gets device info by device ID. Used by presence-service to verify device ownership.
   *
   * @param deviceId the device ID
   * @param requesterUserId the internal requester's user ID (for audit)
   * @return DeviceInfo with deviceId and userId, or 404 if not found
   */
  @GetMapping(value = "/devices/{deviceId}", produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(
      summary = "Get device info (internal)",
      description = "Returns device ownership info. Internal use only.")
  @ApiResponses(
      value = {
        @ApiResponse(
            responseCode = "200",
            description = "Device found",
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = DeviceInfo.class))),
        @ApiResponse(
            responseCode = "404",
            description = "Device not found",
            content = @Content(mediaType = "application/problem+json"))
      })
  public Mono<ResponseEntity<DeviceInfo>> getDevice(
      @Parameter(description = "Device ID", required = true) @PathVariable UUID deviceId,
      @Parameter(description = "Internal requester user ID") @RequestHeader("X-Internal-Requester")
          String requesterUserId) {
    return deviceRepository
        .findByDeviceId(deviceId)
        .map(device -> new DeviceInfo(device.getDeviceId(), device.getUserId()))
        .map(ResponseEntity::ok)
        .defaultIfEmpty(ResponseEntity.notFound().build());
  }

  /**
   * Gets contact status between the requester and a target user. Used by presence-service for
   * presence visibility checks.
   *
   * @param targetUserId the target user ID
   * @param requesterUserId the requester's user ID
   * @return Contact status (PENDING, ACCEPTED, BLOCKED, NOT_FOUND)
   */
  @GetMapping(
      value = "/contacts/{targetUserId}/status",
      produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(
      summary = "Get contact status (internal)",
      description = "Returns the contact status from requester's perspective. Internal use only.")
  @ApiResponses(
      value = {
        @ApiResponse(
            responseCode = "200",
            description = "Contact status retrieved",
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = ContactStatusResponse.class))),
        @ApiResponse(
            responseCode = "404",
            description = "No contact relationship",
            content = @Content(mediaType = "application/problem+json"))
      })
  public Mono<ResponseEntity<ContactStatusResponse>> getContactStatus(
      @Parameter(description = "Target user ID", required = true) @PathVariable UUID targetUserId,
      @Parameter(description = "Internal requester user ID") @RequestHeader("X-Internal-Requester")
          String requesterUserId) {
    UUID requesterId = UUID.fromString(requesterUserId);
    return contactRepository
        .getContactStatus(requesterId, targetUserId)
        .map(status -> new ContactStatusResponse(status))
        .map(ResponseEntity::ok)
        .defaultIfEmpty(ResponseEntity.ok(new ContactStatusResponse("NOT_FOUND")));
  }

  /**
   * Gets list of ACCEPTED contact user IDs for the requester. Used by presence-service for contacts
   * presence list.
   *
   * @param requesterUserId the requester's user ID
   * @return list of accepted contact user IDs
   */
  @GetMapping(value = "/contacts", produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(
      summary = "Get accepted contacts (internal)",
      description = "Returns list of ACCEPTED contact user IDs. Internal use only.")
  @ApiResponses(
      value = {
        @ApiResponse(
            responseCode = "200",
            description = "Contacts retrieved",
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = ContactsListResponse.class)))
      })
  public Mono<ResponseEntity<ContactsListResponse>> getAcceptedContacts(
      @Parameter(description = "Internal requester user ID") @RequestHeader("X-Internal-Requester")
          String requesterUserId) {
    UUID requesterId = UUID.fromString(requesterUserId);
    return contactRepository
        .findAcceptedContacts(requesterId)
        .map(Contact::getContactUserId)
        .collectList()
        .map(ContactsListResponse::new)
        .map(ResponseEntity::ok);
  }

  /** Device info response for internal endpoint. */
  public record DeviceInfo(UUID deviceId, UUID userId) {}

  /** Contact status response for internal endpoint. */
  public record ContactStatusResponse(String status) {}

  /** Contacts list response for internal endpoint. */
  public record ContactsListResponse(List<UUID> contactUserIds) {}
}
