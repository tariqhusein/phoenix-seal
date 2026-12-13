package io.phoenixseal.presence.web;

import io.phoenixseal.common.security.UserContext;
import io.phoenixseal.presence.service.HeartbeatService;
import io.phoenixseal.presence.service.PresenceQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

/**
 * Presence service REST endpoints. All endpoints require valid JWT authentication (validated by
 * gateway). The authenticated user ID is available via {@link UserContext#getUserId()}.
 */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Presence", description = "Device heartbeat and user presence endpoints")
@Validated
public class PresenceController {

  private final HeartbeatService heartbeatService;
  private final PresenceQueryService queryService;

  /**
   * Creates the presence controller.
   *
   * @param heartbeatService service handling device heartbeats
   * @param queryService service handling presence queries
   */
  public PresenceController(HeartbeatService heartbeatService, PresenceQueryService queryService) {
    this.heartbeatService = heartbeatService;
    this.queryService = queryService;
  }

  /**
   * Device heartbeat endpoint. Updates the device's last seen timestamp and TTL.
   *
   * @param deviceId the device ID
   * @param request heartbeat request with optional TTL
   * @return 204 No Content on success
   */
  @PutMapping("/devices/{deviceId}/heartbeat")
  @Operation(
      summary = "Device heartbeat",
      description =
          "Updates the device's heartbeat timestamp and TTL. "
              + "Returns 204 on success. "
              + "TTL defaults to 60 seconds, maximum 300 seconds.")
  @ApiResponses(
      value = {
        @ApiResponse(responseCode = "204", description = "Heartbeat accepted"),
        @ApiResponse(
            responseCode = "400",
            description = "Invalid TTL (INVALID_TTL)",
            content = @Content(mediaType = "application/problem+json")),
        @ApiResponse(
            responseCode = "403",
            description = "Device not owned by user (NOT_DEVICE_OWNER)",
            content = @Content(mediaType = "application/problem+json")),
        @ApiResponse(
            responseCode = "404",
            description = "Device not found",
            content = @Content(mediaType = "application/problem+json")),
        @ApiResponse(
            responseCode = "401",
            description = "Unauthorized - missing or invalid token",
            content = @Content(mediaType = "application/problem+json"))
      })
  public Mono<ResponseEntity<Void>> heartbeat(
      @Parameter(description = "Device ID", required = true) @PathVariable UUID deviceId,
      @Valid @RequestBody HeartbeatRequest request) {
    String requesterUserId = UserContext.getUserId();
    if (requesterUserId == null) {
      return Mono.just(ResponseEntity.status(HttpStatus.UNAUTHORIZED).build());
    }

    return heartbeatService
        .processHeartbeat(deviceId, request, requesterUserId)
        .thenReturn(ResponseEntity.noContent().<Void>build())
        .onErrorResume(
            HeartbeatService.InvalidTtlException.class,
            e ->
                Mono.just(
                    ResponseEntity.badRequest()
                        .header("X-Error-Code", "INVALID_TTL")
                        .<Void>build()))
        .onErrorResume(
            HeartbeatService.NotDeviceOwnerException.class,
            e ->
                Mono.just(
                    ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .header("X-Error-Code", "NOT_DEVICE_OWNER")
                        .<Void>build()))
        .onErrorResume(
            HeartbeatService.DeviceNotFoundException.class,
            e ->
                Mono.just(
                    ResponseEntity.notFound()
                        .header("X-Error-Code", "DEVICE_NOT_FOUND")
                        .<Void>build()));
  }

  /**
   * Gets presence for a specific user.
   *
   * @param userId the target user ID
   * @return PresenceResponse with presence state and optional lastSeenAt
   */
  @GetMapping("/users/{userId}/presence")
  @Operation(
      summary = "Get user presence",
      description =
          "Returns the derived presence for a user. "
              + "Only visible to the user themselves or ACCEPTED contacts. "
              + "Returns 404 for blocked users, pending contacts, or non-contacts (no info leak).")
  @ApiResponses(
      value = {
        @ApiResponse(
            responseCode = "200",
            description = "Presence retrieved",
            content =
                @Content(
                    mediaType = "application/json",
                    schema = @Schema(implementation = PresenceResponse.class))),
        @ApiResponse(
            responseCode = "404",
            description = "User not found or not visible (no info leak)",
            content = @Content(mediaType = "application/problem+json")),
        @ApiResponse(
            responseCode = "401",
            description = "Unauthorized - missing or invalid token",
            content = @Content(mediaType = "application/problem+json"))
      })
  public Mono<ResponseEntity<PresenceResponse>> getUserPresence(
      @Parameter(description = "Target user ID", required = true) @PathVariable UUID userId) {
    String requesterUserId = UserContext.getUserId();
    if (requesterUserId == null) {
      return Mono.just(ResponseEntity.status(HttpStatus.UNAUTHORIZED).build());
    }

    return queryService
        .getUserPresence(userId, requesterUserId)
        .map(ResponseEntity::ok)
        .defaultIfEmpty(ResponseEntity.notFound().build());
  }

  /**
   * Gets paginated presence for all ACCEPTED contacts.
   *
   * @param page page number (0-based, default 0)
   * @param size page size (default 50, max 200)
   * @return paginated presence list
   */
  @GetMapping("/contacts/presence")
  @Operation(
      summary = "List contacts presence",
      description =
          "Returns paginated presence for all ACCEPTED contacts. "
              + "Used for chat list online indicators.")
  @ApiResponses(
      value = {
        @ApiResponse(
            responseCode = "200",
            description = "Contacts presence retrieved",
            content =
                @Content(
                    mediaType = "application/json",
                    schema = @Schema(implementation = ContactsPresenceResponse.class))),
        @ApiResponse(
            responseCode = "401",
            description = "Unauthorized - missing or invalid token",
            content = @Content(mediaType = "application/problem+json"))
      })
  public Mono<ResponseEntity<ContactsPresenceResponse>> getContactsPresence(
      @Parameter(description = "Page number (0-based)") @RequestParam(defaultValue = "0") int page,
      @Parameter(description = "Page size") @RequestParam(defaultValue = "50") int size) {
    String requesterUserId = UserContext.getUserId();
    if (requesterUserId == null) {
      return Mono.just(ResponseEntity.status(HttpStatus.UNAUTHORIZED).build());
    }

    // Validate pagination params
    if (page < 0) {
      page = 0;
    }
    if (size < 1) {
      size = 50;
    }
    if (size > 200) {
      size = 200;
    }

    return queryService.getContactsPresence(requesterUserId, page, size).map(ResponseEntity::ok);
  }
}
