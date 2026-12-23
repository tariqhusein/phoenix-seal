package io.phoenixseal.gateway;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import io.phoenixseal.common.security.UserContext;
import io.phoenixseal.contracts.problem.Problem;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.context.WebSessionServerSecurityContextRepository;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import reactor.core.publisher.Mono;

/**
 * Gateway Spring Security configuration for JWT validation via Keycloak. Validates JWT signatures,
 * issuer, and expiry on protected routes. Extracts {@code sub} claim → {@code userId} → sets {@code
 * X-User-Id} header for downstream services. Also handles WebSocket handshake authentication with
 * strict {@code sub}/{@code dev}/{@code exp} claims.
 */
@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

  private static final String[] PUBLIC_PATHS = {
    "/actuator/**", "/api-docs/**", "/health", "/health/**"
  };

  private static final String X_USER_ID_HEADER = "X-User-Id";
  private static final String X_CORRELATION_ID_HEADER = "X-Correlation-Id";
  private static final String WS_PATH = "/ws";

  @Value(
      "${phoenixseal.keycloak.jwks-uri:${PHOENIXSEAL_KEYCLOAK_JWKS_URI:"
          + "http://localhost:8088/realms/phoenixseal/protocol/openid-connect/certs}}")
  private String jwksUri;

  @Value(
      "${phoenixseal.keycloak.issuer-uri:${PHOENIXSEAL_KEYCLOAK_ISSUER_URI:"
          + "http://localhost:8088/realms/phoenixseal}}")
  private String issuerUri;

  @Value("${phoenixseal.keycloak.clock-skew-seconds:60}")
  private long clockSkewSeconds;

  private final MeterRegistry meterRegistry;

  /**
   * Creates gateway security configuration.
   *
   * @param meterRegistry metrics registry
   */
  public SecurityConfig(MeterRegistry meterRegistry) {
    this.meterRegistry = meterRegistry;
  }

  /**
   * Returns the JWKS URI for Keycloak. Protected for test overriding.
   *
   * @return the JWKS URI
   */
  protected String getJwksUri() {
    return jwksUri;
  }

  /**
   * Creates a reactive JWT decoder that verifies the signature against the realm's JWKS and
   * validates the issuer and expiry claims. Clock skew is configurable so deployments can tolerate
   * small clock differences between the gateway and the identity provider.
   *
   * @return the reactive JWT decoder
   */
  @Bean
  public ReactiveJwtDecoder reactiveJwtDecoder() {
    NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder.withJwkSetUri(jwksUri).build();
    decoder.setJwtValidator(
        new DelegatingOAuth2TokenValidator<>(
            new JwtTimestampValidator(Duration.ofSeconds(clockSkewSeconds)),
            new JwtIssuerValidator(issuerUri),
            new DevClaimValidator()));
    // Failures while fetching the signing keys surface as IllegalStateException, while the
    // security filter chain only routes AuthenticationException failures to the entry point.
    // Wrapping them in BadCredentialsException keeps the original cause chain so the entry
    // point can classify the failure instead of letting it escape as a generic 500.
    return token ->
        decoder
            .decode(token)
            .onErrorMap(
                error -> !(error instanceof AuthenticationException),
                error -> new BadCredentialsException("Token validation failed", error));
  }

  /**
   * Validates the presence and UUID format of the {@code dev} claim required by ADR-0002.
   * Service tokens (with {@code service} role) are exempt from the {@code dev} claim requirement
   * as they are used for internal service-to-service communication.
   */
  private static class DevClaimValidator
      implements org.springframework.security.oauth2.core.OAuth2TokenValidator<Jwt> {
    @Override
    public org.springframework.security.oauth2.core.OAuth2TokenValidatorResult validate(Jwt token) {
      // Check for service role - exempt from dev claim requirement
      var realmAccess = token.getClaimAsMap("realm_access");
      if (realmAccess != null) {
        var rolesList = (java.util.List<String>) realmAccess.get("roles");
        if (rolesList != null && rolesList.contains("service")) {
          return org.springframework.security.oauth2.core.OAuth2TokenValidatorResult.success();
        }
      }

      Object devClaim = token.getClaim("dev");
      if (devClaim == null) {
        return org.springframework.security.oauth2.core.OAuth2TokenValidatorResult.failure(
            new org.springframework.security.oauth2.core.OAuth2Error(
                "INVALID_TOKEN", "Missing dev claim", null));
      }
      try {
        UUID.fromString(devClaim.toString());
      } catch (IllegalArgumentException e) {
        return org.springframework.security.oauth2.core.OAuth2TokenValidatorResult.failure(
            new org.springframework.security.oauth2.core.OAuth2Error(
                "INVALID_TOKEN", "Invalid dev claim format", null));
      }
      return org.springframework.security.oauth2.core.OAuth2TokenValidatorResult.success();
    }
  }

  /**
   * Configures the security filter chain for the gateway.
   *
   * @param http the server HTTP security builder
   * @return the security web filter chain
   */
  @Bean
  @Order(Ordered.HIGHEST_PRECEDENCE)
  public SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http) {
    return http.csrf(csrf -> csrf.disable())
        .httpBasic(basic -> basic.disable())
        .formLogin(form -> form.disable())
        .securityContextRepository(new WebSessionServerSecurityContextRepository())
        .authorizeExchange(
            exchanges ->
                exchanges
                    .pathMatchers(PUBLIC_PATHS)
                    .permitAll()
                    // The dedicated WebSocket filter authenticates before the
                    // upgrade and applies
                    // strict device claims and rate limiting; REST
                    // authentication remains unchanged.
                    .pathMatchers(WS_PATH)
                    .permitAll()
                    .anyExchange()
                    .authenticated())
        .oauth2ResourceServer(
            oauth2 ->
                oauth2
                    .jwt(jwt -> jwt.jwtAuthenticationConverter(this::jwtAuthenticationConverter))
                    .authenticationEntryPoint(this::authenticationEntryPoint)
                    .accessDeniedHandler(this::accessDeniedHandler))
        .exceptionHandling(
            ex ->
                ex.authenticationEntryPoint(this::authenticationEntryPoint)
                    .accessDeniedHandler(this::accessDeniedHandler))
        .build();
  }

  private Mono<? extends AbstractAuthenticationToken> jwtAuthenticationConverter(Jwt jwt) {
    String userId = jwt.getSubject();
    if (userId == null || userId.isBlank()) {
      return Mono.error(new IllegalArgumentException("Missing sub claim"));
    }

    // Extract roles for service-to-service identification
    var realmAccess = jwt.getClaimAsMap("realm_access");
    String roles = "";
    if (realmAccess != null) {
      var rolesList = (java.util.List<String>) realmAccess.get("roles");
      if (rolesList != null && rolesList.contains("service")) {
        roles = "service:";
      }
    }

    String principal = roles + userId;
    // Store the JWT in credentials so downstream filters can extract the dev claim
    return Mono.just(
        new UsernamePasswordAuthenticationToken(
            principal, jwt, java.util.Collections.emptyList()));
  }

  /**
   * Handles authentication failures and maps them to RFC 7807 problem responses. Package-private
   * for testing.
   *
   * @param exchange the server web exchange
   * @param ex the authentication exception
   * @return a Mono that completes when the response is written
   */
  Mono<Void> authenticationEntryPoint(ServerWebExchange exchange, AuthenticationException ex) {
    ServerHttpResponse response = exchange.getResponse();
    response.setStatusCode(HttpStatus.UNAUTHORIZED);
    response.getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
    response.getHeaders().setContentType(MediaType.parseMediaType("application/problem+json"));

    Problem problem = new Problem();
    problem.setType("urn:phoenixseal:problem:unauthorized");
    problem.setTitle("Unauthorized");
    problem.setStatus(401);
    problem.setInstance(exchange.getRequest().getPath().value());
    problem.setCorrelationId(UserContext.getCorrelationId());

    boolean jwtFailure = hasCause(ex, JwtException.class);
    boolean providerUnavailable = hasCause(ex, java.io.IOException.class);
    boolean expired = jwtFailure && causeMessagesContain(ex, "expired");

    String code;
    String detail;
    Integer retryAfter = null;
    if (providerUnavailable) {
      response.setStatusCode(HttpStatus.SERVICE_UNAVAILABLE);
      problem.setStatus(503);
      code = "IDENTITY_PROVIDER_DOWN";
      detail = "Identity provider temporarily unavailable";
    } else if (expired) {
      code = "TOKEN_EXPIRED";
      detail = "Access token expired";
      retryAfter = 60; // seconds until the client should retry with a refreshed token
    } else if (jwtFailure) {
      code = "INVALID_TOKEN";
      detail = "Invalid token";
    } else {
      code = "UNAUTHENTICATED";
      detail = "Authentication required";
    }

    problem.setCode(code);
    problem.setDetail(detail);

    if (retryAfter != null) {
      response.getHeaders().set("Retry-After", retryAfter.toString());
    }

    return writeProblem(response, problem);
  }

  /**
   * Handles access denied failures and maps them to RFC 7807 problem responses. Package-private for
   * testing.
   *
   * @param exchange the server web exchange
   * @param ex the access denied exception
   * @return a Mono that completes when the response is written
   */
  Mono<Void> accessDeniedHandler(
      ServerWebExchange exchange, org.springframework.security.access.AccessDeniedException ex) {
    ServerHttpResponse response = exchange.getResponse();
    response.setStatusCode(HttpStatus.FORBIDDEN);
    response.getHeaders().setContentType(MediaType.parseMediaType("application/problem+json"));

    Problem problem = new Problem();
    problem.setType("urn:phoenixseal:problem:forbidden");
    problem.setTitle("Forbidden");
    problem.setStatus(403);
    problem.setDetail("Access denied");
    problem.setInstance(exchange.getRequest().getPath().value());
    problem.setCode("FORBIDDEN");
    problem.setCorrelationId(UserContext.getCorrelationId());

    return writeProblem(response, problem);
  }

  /**
   * Validates WebSocket handshake JWT token for {@code /ws} endpoint. Performs strict checks: UUID
   * {@code sub}, UUID {@code dev}, numeric {@code exp}, no service tokens, strict expiry (no clock
   * skew extension). Increments auth refused counter on failure.
   *
   * @param exchange the server web exchange
   * @param token the JWT token
   * @return Mono with validated userId and deviceId, or error
   */
  public Mono<WsAuthResult> validateWebSocketToken(ServerWebExchange exchange, String token) {
    return reactiveJwtDecoder()
        .decode(token)
        .flatMap(
            jwt -> {
              // Check for service role
              var realmAccess = jwt.getClaimAsMap("realm_access");
              if (realmAccess != null) {
                var rolesList = (java.util.List<String>) realmAccess.get("roles");
                if (rolesList != null && rolesList.contains("service")) {
                  incrementAuthRefused();
                  return Mono.error(
                      new WsAuthException(
                          "FORBIDDEN",
                          "Service tokens not allowed for WebSocket",
                          HttpStatus.FORBIDDEN));
                }
              }

              // Validate sub claim (userId)
              String userId = jwt.getSubject();
              if (userId == null || userId.isBlank()) {
                incrementAuthRefused();
                return Mono.error(
                    new WsAuthException(
                        "INVALID_TOKEN", "Missing sub claim", HttpStatus.UNAUTHORIZED));
              }
              try {
                UUID.fromString(userId);
              } catch (IllegalArgumentException e) {
                incrementAuthRefused();
                return Mono.error(
                    new WsAuthException(
                        "INVALID_TOKEN", "Invalid sub claim format", HttpStatus.UNAUTHORIZED));
              }

              // Validate dev claim (deviceId) - required for WebSocket
              Object devClaim = jwt.getClaim("dev");
              if (devClaim == null) {
                incrementAuthRefused();
                return Mono.error(
                    new WsAuthException(
                        "INVALID_TOKEN", "Missing dev claim", HttpStatus.UNAUTHORIZED));
              }
              String deviceId = devClaim.toString();
              try {
                UUID.fromString(deviceId);
              } catch (IllegalArgumentException e) {
                incrementAuthRefused();
                return Mono.error(
                    new WsAuthException(
                        "INVALID_TOKEN", "Invalid dev claim format", HttpStatus.UNAUTHORIZED));
              }

              // Validate exp claim - strict, no clock skew for WebSocket
              Long exp = jwt.getExpiresAt() != null ? jwt.getExpiresAt().getEpochSecond() : null;
              if (exp == null) {
                incrementAuthRefused();
                return Mono.error(
                    new WsAuthException(
                        "INVALID_TOKEN", "Missing exp claim", HttpStatus.UNAUTHORIZED));
              }
              long now = Instant.now().getEpochSecond();
              if (exp <= now) {
                incrementAuthRefused();
                WsAuthException ex =
                    new WsAuthException(
                        "TOKEN_EXPIRED", "Access token expired", HttpStatus.UNAUTHORIZED);
                ex.setRetryAfter(60);
                return Mono.error(ex);
              }

              return Mono.just(new WsAuthResult(userId, deviceId, Instant.ofEpochSecond(exp)));
            })
        .onErrorMap(
            error -> {
              if (error instanceof WsAuthException) {
                return error;
              }
              if (hasCause(error, java.io.IOException.class)) {
                incrementAuthRefused();
                return new WsAuthException(
                    "IDENTITY_PROVIDER_DOWN",
                    "Identity provider temporarily unavailable",
                    HttpStatus.SERVICE_UNAVAILABLE);
              }
              if (hasCause(error, JwtException.class)) {
                incrementAuthRefused();
                return new WsAuthException(
                    "INVALID_TOKEN", "Invalid token", HttpStatus.UNAUTHORIZED);
              }
              incrementAuthRefused();
              return new WsAuthException(
                  "UNAUTHENTICATED", "Authentication required", HttpStatus.UNAUTHORIZED);
            });
  }

  private void incrementAuthRefused() {
    meterRegistry.counter("phoenixseal.realtime.auth.refused").increment();
  }

  /** Records a WebSocket handshake rejected before JWT decoding. */
  public void recordWebSocketAuthRefusal() {
    incrementAuthRefused();
  }

  private Mono<Void> writeProblem(ServerHttpResponse response, Problem problem) {
    try {
      byte[] body = new ObjectMapper().writeValueAsBytes(problem);
      DataBuffer buffer = response.bufferFactory().wrap(body);
      return response.writeWith(Mono.just(buffer)).then();
    } catch (Exception e) {
      return Mono.empty();
    }
  }

  /**
   * Returns whether the exception chain contains an instance of the given type.
   *
   * @param throwable the exception to inspect
   * @param type the type to look for
   * @return true when the type appears anywhere in the cause chain
   */
  private static boolean hasCause(Throwable throwable, Class<? extends Throwable> type) {
    for (Throwable current = throwable; current != null; current = current.getCause()) {
      if (type.isInstance(current)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns whether any message in the exception chain contains the given fragment.
   *
   * @param throwable the exception to inspect
   * @param fragment the case-insensitive fragment to look for
   * @return true when a message contains the fragment
   */
  private static boolean causeMessagesContain(Throwable throwable, String fragment) {
    for (Throwable current = throwable; current != null; current = current.getCause()) {
      String message = current.getMessage();
      if (message != null && message.toLowerCase(java.util.Locale.ROOT).contains(fragment)) {
        return true;
      }
    }
    return false;
  }

  private static final String X_DEVICE_ID_HEADER = "X-Device-Id";

  /**
   * Filter that extracts the authenticated user ID and device ID from the SecurityContext and sets
   * the X-User-Id and X-Device-Id headers for downstream services. Runs after Spring Security
   * authentication (the security chain itself is ordered at -100), so the principal is already
   * populated when this filter reads it.
   */
  @Bean
  @Order(0)
  public WebFilter userIdHeaderFilter() {
    return (exchange, chain) ->
        exchange
            .getPrincipal()
            .flatMap(
                principal -> {
                  String principalName = principal.getName(); // Format: "service:userId" or
                  // "userId"

                  // Extract the JWT from the authentication credentials to get the dev claim
                  String deviceId = extractDeviceIdFromPrincipal(principal);

                  String incomingCorrelationId =
                      exchange.getRequest().getHeaders().getFirst(X_CORRELATION_ID_HEADER);
                  String forwardedCorrelationId =
                      incomingCorrelationId == null || incomingCorrelationId.isBlank()
                          ? UUID.randomUUID().toString()
                          : incomingCorrelationId;

                  // Set UserContext for gateway's own use
                  UserContext.set(principalName, forwardedCorrelationId);

                  // Replace, never append: caller-supplied X-User-Id and X-Device-Id must not
                  // survive validation.
                  ServerHttpRequest mutatedRequest =
                      exchange
                          .getRequest()
                          .mutate()
                          .headers(
                              headers -> {
                                headers.remove(X_USER_ID_HEADER);
                                headers.set(X_USER_ID_HEADER, principalName);
                                headers.remove(X_DEVICE_ID_HEADER);
                                if (deviceId != null) {
                                  headers.set(X_DEVICE_ID_HEADER, deviceId);
                                }
                                headers.set(X_CORRELATION_ID_HEADER, forwardedCorrelationId);
                              })
                          .build();
                  return chain.filter(exchange.mutate().request(mutatedRequest).build());
                })
            .switchIfEmpty(chain.filter(exchange))
            .doFinally(signal -> UserContext.clear());
  }

  /**
   * Extracts the device ID from the principal's JWT credentials.
   *
   * @param principal the authenticated principal
   * @return the device ID from the dev claim, or null if not present
   */
  private String extractDeviceIdFromPrincipal(Object principal) {
    if (!(principal instanceof AbstractAuthenticationToken)) {
      return null;
    }
    var auth = (AbstractAuthenticationToken) principal;
    Object credentials = auth.getCredentials();
    if (!(credentials instanceof Jwt)) {
      return null;
    }
    var jwt = (Jwt) credentials;
    Object devClaim = jwt.getClaim("dev");
    return devClaim != null ? devClaim.toString() : null;
  }

  /** WebSocket authentication result. */
  public record WsAuthResult(String userId, String deviceId, Instant expiresAt) {}

  /** Authentication failure raised during WebSocket validation. */
  public static class WsAuthException extends RuntimeException {
    private final String code;
    private final HttpStatus status;
    private Integer retryAfter;

    /**
     * Creates a WebSocket authentication exception.
     *
     * @param code machine-readable error code
     * @param message human-readable error message
     * @param status HTTP response status
     */
    public WsAuthException(String code, String message, HttpStatus status) {
      super(message);
      this.code = code;
      this.status = status;
    }

    public String getCode() {
      return code;
    }

    public HttpStatus getStatus() {
      return status;
    }

    public Integer getRetryAfter() {
      return retryAfter;
    }

    public void setRetryAfter(Integer retryAfter) {
      this.retryAfter = retryAfter;
    }
  }
}
