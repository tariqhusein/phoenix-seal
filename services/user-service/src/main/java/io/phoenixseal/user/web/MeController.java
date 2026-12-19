package io.phoenixseal.user.web;

import io.phoenixseal.common.security.UserContext;
import io.phoenixseal.user.model.User;
import io.phoenixseal.user.repository.UserRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

/**
 * Current user identity endpoints. Protected by gateway JWT validation; the authenticated user ID
 * is provided via the trusted {@code X-User-Id} header set by the gateway.
 */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Current User", description = "Endpoints for the authenticated user's identity")
public class MeController {

  private final UserRepository userRepository;

  /** Creates the current-user controller. */
  public MeController(UserRepository userRepository) {
    this.userRepository = userRepository;
  }

  /**
   * Returns the authenticated user's identifier.
   *
   * @return the user ID from the gateway-validated token
   */
  @GetMapping(value = "/me", produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(
      summary = "Get current user ID",
      description = "Returns the authenticated user's identifier")
  @ApiResponses(
      value = {
        @ApiResponse(
            responseCode = "200",
            description = "Successfully retrieved user ID",
            content =
                @Content(
                    mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = MeResponse.class))),
        @ApiResponse(
            responseCode = "401",
            description = "Unauthorized - missing or invalid token",
            content = @Content(mediaType = "application/problem+json"))
      })
  public ResponseEntity<MeResponse> me() {
    String userId = UserContext.getUserId();
    if (userId == null) {
      // This should not happen if gateway auth is working correctly
      return ResponseEntity.status(401).build();
    }
    return ResponseEntity.ok(new MeResponse(userId));
  }

  /** Reads the authenticated user's profile, returning empty optional fields when absent. */
  @GetMapping(value = "/me/profile", produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(summary = "Get current user profile")
  public Mono<ResponseEntity<ProfileResponse>> profile() {
    String userId = UserContext.getUserId();
    if (userId == null) {
      return Mono.just(ResponseEntity.status(401).build());
    }
    UUID parsedUserId = parseUserId(userId);
    if (parsedUserId == null) {
      return Mono.just(ResponseEntity.ok(new ProfileResponse(null, null, null)));
    }
    return userRepository.findById(parsedUserId)
        .map(MeController::profileResponse)
        .map(ResponseEntity::ok)
        .defaultIfEmpty(ResponseEntity.ok(new ProfileResponse(null, null, null)));
  }

  /** Persists the supplied subset of profile fields for the authenticated user. */
  @PatchMapping(value = "/me/profile", consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(summary = "Update current user profile")
  public Mono<ResponseEntity<ProfileResponse>> updateProfile(
      @RequestBody ProfileUpdate request) {
    String userId = UserContext.getUserId();
    if (userId == null) {
      return Mono.just(ResponseEntity.status(401).build());
    }
    UUID id = parseUserId(userId);
    if (id == null) {
      return Mono.just(ResponseEntity.badRequest().build());
    }
    return userRepository.findById(id)
        .defaultIfEmpty(new User(id, id.toString(), null))
        .flatMap(user -> {
          if (request.displayName() != null) {
            user.setDisplayName(request.displayName());
          }
          if (request.about() != null) {
            user.setAbout(request.about());
          }
          if (request.avatarUrl() != null) {
            user.setAvatarUrl(request.avatarUrl());
          }
          user.setUpdatedAt(java.time.Instant.now());
          return userRepository.save(user);
        })
        .map(MeController::profileResponse)
        .map(ResponseEntity::ok);
  }

  private static ProfileResponse profileResponse(User user) {
    return new ProfileResponse(user.getDisplayName(), user.getAbout(), user.getAvatarUrl());
  }

  private static UUID parseUserId(String userId) {
    try {
      return UUID.fromString(userId);
    } catch (IllegalArgumentException ex) {
      return null;
    }
  }

  /** Response for the {@code /me} endpoint. */
  public record MeResponse(String userId) {}

  /** Profile response DTO. */
  public record ProfileResponse(String displayName, String about, String avatarUrl) {}

  /** Profile patch DTO. */
  public record ProfileUpdate(String displayName, String about, String avatarUrl) {}
}
