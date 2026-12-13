package io.phoenixseal.user.web;

import io.phoenixseal.common.security.UserContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Current user identity endpoints. Protected by gateway JWT validation; the authenticated user ID
 * is provided via the trusted {@code X-User-Id} header set by the gateway.
 */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Current User", description = "Endpoints for the authenticated user's identity")
public class MeController {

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

  /**
   * Placeholder for user profile endpoint (implemented in Story 2.2).
   *
   * @return 404 Not Found until fully implemented
   */
  @GetMapping(value = "/me/profile", produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(
      summary = "Get current user profile (stub)",
      description = "Returns 404 until Story 2.2 implements this")
  @ApiResponses(
      value = {
        @ApiResponse(
            responseCode = "404",
            description = "Not implemented yet",
            content = @Content(mediaType = "application/problem+json")),
        @ApiResponse(
            responseCode = "401",
            description = "Unauthorized - missing or invalid token",
            content = @Content(mediaType = "application/problem+json"))
      })
  public ResponseEntity<Map<String, Object>> profile() {
    return ResponseEntity.notFound().build();
  }

  /** Response for the {@code /me} endpoint. */
  public record MeResponse(String userId) {}
}
