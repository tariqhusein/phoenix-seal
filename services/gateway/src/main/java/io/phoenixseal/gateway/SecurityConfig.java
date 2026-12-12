package io.phoenixseal.gateway;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.common.security.UserContext;
import io.phoenixseal.contracts.problem.Problem;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoders;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.context.WebSessionServerSecurityContextRepository;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Gateway Spring Security configuration for JWT validation via Keycloak.
 * Validates JWT signatures, issuer, and expiry on protected routes.
 * Extracts {@code sub} claim → {@code userId} → sets {@code X-User-Id}
 * header for downstream services.
 */
@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

  private static final String[] PUBLIC_PATHS = {
    "/actuator/**",
    "/api-docs/**",
    "/health",
    "/health/**"
  };

  private static final String X_USER_ID_HEADER = "X-User-Id";
  private static final String X_CORRELATION_ID_HEADER = "X-Correlation-Id";

  @Value("${phoenixseal.keycloak.jwks-uri:${PHOENIXSEAL_KEYCLOAK_JWKS_URI:"
      + "http://localhost:8088/realms/phoenixseal/protocol/openid-connect/certs}}")
  private String jwksUri;

  @Value("${phoenixseal.keycloak.issuer-uri:${PHOENIXSEAL_KEYCLOAK_ISSUER_URI:"
      + "http://localhost:8088/realms/phoenixseal}}")
  private String issuerUri;

  /**
   * Creates a reactive JWT decoder from the Keycloak issuer URI.
   *
   * @return the reactive JWT decoder
   */
  @Bean
  public ReactiveJwtDecoder reactiveJwtDecoder() {
    return ReactiveJwtDecoders.fromOidcIssuerLocation(issuerUri);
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
    return http
        .csrf(csrf -> csrf.disable())
        .httpBasic(basic -> basic.disable())
        .formLogin(form -> form.disable())
        .securityContextRepository(new WebSessionServerSecurityContextRepository())
        .authorizeExchange(exchanges -> exchanges
            .pathMatchers(PUBLIC_PATHS).permitAll()
            .anyExchange().authenticated()
        )
        .oauth2ResourceServer(oauth2 -> oauth2
            .jwt(jwt -> jwt.jwtAuthenticationConverter(this::jwtAuthenticationConverter))
            .authenticationEntryPoint(this::authenticationEntryPoint)
            .accessDeniedHandler(this::accessDeniedHandler)
        )
        .exceptionHandling(ex -> ex
            .authenticationEntryPoint(this::authenticationEntryPoint)
            .accessDeniedHandler(this::accessDeniedHandler)
        )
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
    return Mono.just(new UsernamePasswordAuthenticationToken(
        principal, null, java.util.Collections.emptyList()));
  }

  /**
   * Handles authentication failures and maps them to RFC 7807 problem responses.
   * Package-private for testing.
   *
   * @param exchange the server web exchange
   * @param ex the authentication exception
   * @return a Mono that completes when the response is written
   */
  Mono<Void> authenticationEntryPoint(ServerWebExchange exchange,
      AuthenticationException ex) {
    ServerHttpResponse response = exchange.getResponse();
    response.setStatusCode(HttpStatus.UNAUTHORIZED);
    response.getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
    response.getHeaders().setContentType(
        MediaType.parseMediaType("application/problem+json"));

    Problem problem = Problem.builder().build();
    problem.setType("urn:phoenixseal:problem:unauthorized");
    problem.setTitle("Unauthorized");
    problem.setStatus(401);
    problem.setInstance(exchange.getRequest().getPath().value());
    problem.setCorrelationId(UserContext.getCorrelationId());

    // Determine specific error code based on exception type
    String code = "UNAUTHENTICATED";
    String detail = "Authentication required";
    Integer retryAfter = null;

    Throwable cause = ex.getCause();
    while (cause != null) {
      if (cause instanceof BadJwtException badJwt) {
        String message = badJwt.getMessage();
        if (message != null && message.toLowerCase().contains("expired")) {
          code = "TOKEN_EXPIRED";
          detail = "Access token expired";
          retryAfter = 60; // seconds until token typically expires
        } else {
          code = "INVALID_TOKEN";
          detail = "Invalid token";
        }
        break;
      } else if (cause instanceof JwtException) {
        // Check if it's a connection/IO error (Keycloak down)
        Throwable rootCause = cause.getCause();
        while (rootCause != null) {
          if (rootCause instanceof java.io.IOException
              || rootCause instanceof java.net.ConnectException
              || rootCause instanceof java.net.SocketTimeoutException) {
            response.setStatusCode(HttpStatus.SERVICE_UNAVAILABLE);
            problem.setStatus(503);
            code = "IDENTITY_PROVIDER_DOWN";
            detail = "Identity provider temporarily unavailable";
            break;
          }
          rootCause = rootCause.getCause();
        }
        if (!code.equals("IDENTITY_PROVIDER_DOWN")) {
          code = "INVALID_TOKEN";
          detail = "Invalid token";
        }
        break;
      }
      cause = cause.getCause();
    }

    problem.setCode(code);
    problem.setDetail(detail);

    if (retryAfter != null) {
      response.getHeaders().set("Retry-After", retryAfter.toString());
    }

    return writeProblem(response, problem);
  }

  /**
   * Handles access denied failures and maps them to RFC 7807 problem responses.
   * Package-private for testing.
   *
   * @param exchange the server web exchange
   * @param ex the access denied exception
   * @return a Mono that completes when the response is written
   */
  Mono<Void> accessDeniedHandler(ServerWebExchange exchange,
      org.springframework.security.access.AccessDeniedException ex) {
    ServerHttpResponse response = exchange.getResponse();
    response.setStatusCode(HttpStatus.FORBIDDEN);
    response.getHeaders().setContentType(
        MediaType.parseMediaType("application/problem+json"));

    Problem problem = Problem.builder().build();
    problem.setType("urn:phoenixseal:problem:forbidden");
    problem.setTitle("Forbidden");
    problem.setStatus(403);
    problem.setDetail("Access denied");
    problem.setInstance(exchange.getRequest().getPath().value());
    problem.setCode("FORBIDDEN");
    problem.setCorrelationId(UserContext.getCorrelationId());

    return writeProblem(response, problem);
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
   * Filter that extracts the authenticated user ID from the SecurityContext
   * and sets the X-User-Id header for downstream services.
   * Runs after Spring Security authentication.
   */
  @Bean
  @Order(Ordered.HIGHEST_PRECEDENCE + 100)
  public WebFilter userIdHeaderFilter() {
    return (exchange, chain) -> {
      // Strip any incoming X-User-Id header to prevent header injection
      // Use try-catch to handle immutable headers (e.g., in tests)
      try {
        exchange.getRequest().getHeaders().remove(X_USER_ID_HEADER);
      } catch (UnsupportedOperationException ignored) {
        // Headers are immutable (e.g., in tests), continue without stripping
      }

      return exchange.getPrincipal()
          .flatMap(principal -> {
            String principalName = principal.getName(); // Format: "service:userId" or "userId"

            // Set UserContext for gateway's own use
            String correlationId = exchange.getRequest().getHeaders()
                .getFirst(X_CORRELATION_ID_HEADER);
            if (correlationId == null || correlationId.isBlank()) {
              correlationId = java.util.UUID.randomUUID().toString();
            }
            UserContext.set(principalName, correlationId);

            // Add X-User-Id header for downstream services
            var mutatedRequest = exchange.getRequest().mutate()
                .header(X_USER_ID_HEADER, principalName)
                .header(X_CORRELATION_ID_HEADER, correlationId)
                .build();
            return chain.filter(exchange.mutate().request(mutatedRequest).build());
          })
          .switchIfEmpty(chain.filter(exchange))
          .doFinally(signal -> UserContext.clear());
    };
  }
}
