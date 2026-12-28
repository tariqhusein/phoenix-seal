package io.phoenixseal.common.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.common.CorrelationIdHolder;
import io.phoenixseal.common.security.SharedSecretJwtClaims;
import io.phoenixseal.common.security.SharedSecretJwtException;
import io.phoenixseal.common.security.SharedSecretJwtValidator;
import io.phoenixseal.contracts.problem.Problem;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Servlet authentication filter. In local dev mode, when {@code phoenixseal.dev.jwt.secret} is
 * configured, it protects {@code /api/v1/**} with HS256 tokens signed with the shared secret and
 * carrying claims {@code sub} and {@code dev}; otherwise 401 {@code application/problem+json} with
 * {@code WWW-Authenticate: Bearer}. The token is never echoed in error bodies (ADR-0002 &#167;1,
 * &#167;6).
 *
 * <p>When no shared secret is configured, the gateway is the authentication boundary (ADR-0003):
 * the filter instead copies the gateway-set {@code X-User-Id} and {@code X-Device-Id} headers into
 * the {@code phoenixseal.sub} and {@code phoenixseal.device} request attributes so controllers
 * written for the shared-secret claims keep working behind the gateway.
 */
@Component
public class SharedSecretJwtAuthenticationFilter extends OncePerRequestFilter {

  private static final Logger LOG =
      LoggerFactory.getLogger(SharedSecretJwtAuthenticationFilter.class);

  private static final String HEADER = "Authorization";
  private static final String BEARER = "Bearer ";

  private final SharedSecretJwtValidator validator;
  private final ObjectMapper mapper = new ObjectMapper();

  /** Wires the filter to the shared-secret JWT validator. */
  public SharedSecretJwtAuthenticationFilter(SharedSecretJwtValidator validator) {
    this.validator = validator;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    String path = request.getRequestURI();
    return !path.startsWith("/api/v1/");
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    try {
      doFilter0(request, response, chain);
    } catch (Exception e) {
      LOG.warn("Auth filter threw for {}", request.getRequestURI(), e);
      throw e;
    }
  }

  private void doFilter0(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    if (!validator.isConfigured()) {
      copyGatewayIdentity(request);
      chain.doFilter(request, response);
      return;
    }
    String auth = request.getHeader(HEADER);
    SharedSecretJwtClaims claims;
    try {
      if (auth == null || !auth.startsWith(BEARER)) {
        throw new SharedSecretJwtException(401, "missing bearer token");
      }
      claims = validator.validate(auth.substring(BEARER.length()));
    } catch (SharedSecretJwtException e) {
      writeUnauthorized(request, response, e.getMessage(), CorrelationIdHolder.get());
      return;
    }
    try {
      request.setAttribute("phoenixseal.sub", UUID.fromString(claims.sub()));
      request.setAttribute("phoenixseal.device", UUID.fromString(claims.device()));
    } catch (IllegalArgumentException e) {
      writeUnauthorized(request, response, "invalid identity claims", CorrelationIdHolder.get());
      return;
    }
    chain.doFilter(request, response);
  }

  private static void copyGatewayIdentity(HttpServletRequest request) {
    Object existingSub = request.getAttribute("phoenixseal.sub");
    if (existingSub == null) {
      String userId = request.getHeader("X-User-Id");
      if (userId != null && !userId.isBlank()) {
        request.setAttribute("phoenixseal.sub", userId);
      }
    }
    Object existingDevice = request.getAttribute("phoenixseal.device");
    if (existingDevice == null) {
      String deviceId = request.getHeader("X-Device-Id");
      if (deviceId != null && !deviceId.isBlank()) {
        request.setAttribute("phoenixseal.device", deviceId);
      }
    }
  }

  private void writeUnauthorized(
      HttpServletRequest request, HttpServletResponse response, String detail, String correlationId)
      throws IOException {
    Problem problem = new Problem();
    problem.setType("urn:phoenixseal:problem:unauthorized");
    problem.setTitle("Unauthorized");
    problem.setStatus(401);
    problem.setDetail(detail);
    problem.setInstance(currentPath(request));
    problem.setCode("unauthorized");
    problem.setCorrelationId(correlationId);
    response.setStatus(401);
    response.setHeader("WWW-Authenticate", "Bearer");
    response.setContentType("application/problem+json");
    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    try {
      response.getWriter().write(mapper.writeValueAsString(problem));
    } catch (IOException e) {
      LOG.debug("Unable to serialize 401 problem body for {}", currentPath(request), e);
      // Status and headers are already set; keep the 401 even if the body cannot be
      // serialized so a Jackson failure never masks the auth outcome.
    }
  }

  private String currentPath(HttpServletRequest request) {
    return request.getRequestURI(); // instance = path without query string
  }
}
