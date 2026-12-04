package io.phoenixseal.gateway;

import java.nio.charset.StandardCharsets;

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

import com.fasterxml.jackson.databind.ObjectMapper;

import io.phoenixseal.common.CorrelationIdHolder;
import io.phoenixseal.contracts.problem.Problem;
import io.phoenixseal.common.security.DevJwtException;
import io.phoenixseal.common.security.DevJwtValidator;

import reactor.core.publisher.Mono;

/**
 * WebFlux dev-JWT authentication filter. Protects {@code /api/v1/**}: a valid HS256 dev
 * JWT with claims {@code sub} and {@code dev} is required, otherwise 401
 * {@code application/problem+json} with {@code WWW-Authenticate: Bearer}. The token is
 * never echoed in error bodies (ADR-0002 &#167;1, &#167;6).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1000)
public class GatewayDevJwtFilter implements WebFilter {

    private static final String HEADER = "Authorization";
    private static final String BEARER = "Bearer ";

    private final DevJwtValidator validator;
    private final ObjectMapper mapper = new ObjectMapper();

    public GatewayDevJwtFilter(@Value("${phoenixseal.dev.jwt.secret:}") String secret) {
        this.validator = new DevJwtValidator(secret);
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
                throw new DevJwtException(401, "missing bearer token");
            }
            validator.validate(auth.substring(BEARER.length()));
        } catch (DevJwtException e) {
            return writeUnauthorized(exchange, e.getMessage());
        }
        return chain.filter(exchange);
    }

    private Mono<Void> writeUnauthorized(ServerWebExchange exchange, String detail) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.UNAUTHORIZED);
        response.getHeaders().set("WWW-Authenticate", "Bearer");
        response.getHeaders().setContentType(MediaType.parseMediaType("application/problem+json"));
        Problem problem = new Problem();
        problem.setType("urn:phoenixseal:problem:unauthorized");
        problem.setTitle("Unauthorized");
        problem.setStatus(401);
        problem.setDetail(detail);
        problem.setInstance(exchange.getRequest().getPath().value());
        problem.setCode("unauthorized");
        problem.setCorrelationId(CorrelationIdHolder.get());
        try {
            byte[] body = mapper.writeValueAsBytes(problem);
            return exchange.getResponse().writeWith(
                    Mono.just(exchange.getResponse().bufferFactory().wrap(body))).then();
        } catch (Exception e) {
            return Mono.error(e);
        }
    }
}
