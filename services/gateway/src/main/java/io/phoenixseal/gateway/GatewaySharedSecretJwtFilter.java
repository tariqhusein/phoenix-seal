package io.phoenixseal.gateway;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.common.CorrelationIdHolder;
import io.phoenixseal.common.security.SharedSecretJwtException;
import io.phoenixseal.common.security.SharedSecretJwtValidator;
import io.phoenixseal.contracts.problem.Problem;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * WebFlux shared-secret JWT authentication filter. Protects {@code /api/v1/**}: a valid HS256 JWT
 * signed with the shared secret and carrying claims {@code sub} and {@code dev} is required,
 * otherwise 401 {@code application/problem+json} with {@code WWW-Authenticate: Bearer}. The token
 * is never echoed in error bodies (ADR-0002 &#167;1, &#167;6).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1000)
public class GatewaySharedSecretJwtFilter implements WebFilter {

  private static final String HEADER = "Authorization";
  private static final String BEARER = "Bearer ";

  private final SharedSecretJwtValidator validator;
  private final ObjectMapper mapper = new ObjectMapper();

  /** Builds the filter's validator from the configured shared secret. */
  public GatewaySharedSecretJwtFilter(@Value("${phoenixseal.dev.jwt.secret:}") String secret) {
    this.validator = new SharedSecretJwtValidator(secret);
  }

  @Override
  public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
    String path = exchange.getRequest().getPath().value();
    if (!path.startsWith("/api/v1/")) {
      return chain.filter(exchange);
    }
    String auth = exchange.getRequest().getHeaders().getFirst(HEADER);
    try {
      if (auth == null || !auth.startsWith(BEARER)) {
        throw new SharedSecretJwtException(401, "missing bearer token");
      }
      validator.validate(auth.substring(BEARER.length()));
    } catch (SharedSecretJwtException e) {
      return writeUnauthorized(exchange, e.getMessage());
    }
    return chain.filter(exchange);
  }

  private Mono<Void> writeUnauthorized(ServerWebExchange exchange, String detail) {
    ServerHttpResponse response = exchange.getResponse();
    response.setStatusCode(HttpStatus.UNAUTHORIZED);
    response.getHeaders().set("WWW-Authenticate", "Bearer");
    response.getHeaders().setContentType(MediaType.parseMediaType("application/problem+json"));
    Problem problem = Problem.builder().build();
    problem.setType("urn:phoenixseal:problem:unauthorized");
    problem.setTitle("Unauthorized");
    problem.setStatus(401);
    problem.setDetail(detail);
    problem.setInstance(exchange.getRequest().getPath().value());
    problem.setCode("unauthorized");
    problem.setCorrelationId(CorrelationIdHolder.get());
    try {
      byte[] body = mapper.writeValueAsBytes(problem);
      return exchange
          .getResponse()
          .writeWith(Mono.just(exchange.getResponse().bufferFactory().wrap(body)))
          .then();
    } catch (Exception e) {
      // Status and headers are already set; keep the 401 even if the body cannot be
      // serialized so a Jackson failure never masks the auth outcome.
      return Mono.empty();
    }
  }
}
