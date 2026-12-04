package io.phoenixseal.common.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.phoenixseal.common.CorrelationIdHolder;
import io.phoenixseal.contracts.problem.Problem;
import io.phoenixseal.common.security.DevJwtClaims;
import io.phoenixseal.common.security.DevJwtException;
import io.phoenixseal.common.security.DevJwtValidator;

/**
 * Servlet dev-JWT authentication filter. Protects {@code /api/v1/**}: a valid HS256 dev
 * JWT with claims {@code sub} and {@code dev} is required, otherwise 401
 * {@code application/problem+json} with {@code WWW-Authenticate: Bearer}. The token is
 * never echoed in error bodies (ADR-0002 &#167;1, &#167;6).
 */
@Component
public class DevJwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger LOG = LoggerFactory.getLogger(DevJwtAuthenticationFilter.class);

    private static final String HEADER = "Authorization";
    private static final String BEARER = "Bearer ";

    private final DevJwtValidator validator;
    private final ObjectMapper mapper = new ObjectMapper();

    public DevJwtAuthenticationFilter(DevJwtValidator validator) {
        this.validator = validator;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !path.startsWith("/api/v1/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            doFilter0(request, response, chain);
        } catch (Exception e) {
            LOG.warn("Auth filter threw for {}", request.getRequestURI(), e);
            throw e;
        }
    }

    private void doFilter0(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String auth = request.getHeader(HEADER);
        DevJwtClaims claims;
        try {
            if (auth == null || !auth.startsWith(BEARER)) {
                throw new DevJwtException(401, "missing bearer token");
            }
            claims = validator.validate(auth.substring(BEARER.length()));
        } catch (DevJwtException e) {
            writeUnauthorized(request, response, e.getMessage(), CorrelationIdHolder.get());
            return;
        }
        try {
            request.setAttribute("phoenixseal.sub", UUID.fromString(claims.sub()));
            request.setAttribute("phoenixseal.dev", UUID.fromString(claims.dev()));
        } catch (IllegalArgumentException e) {
            writeUnauthorized(request, response, "invalid identity claims", CorrelationIdHolder.get());
            return;
        }
        chain.doFilter(request, response);
    }

    private void writeUnauthorized(HttpServletRequest request, HttpServletResponse response, String detail,
                                   String correlationId) throws IOException {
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
            // Status and headers are already set; keep the 401 even if the body cannot be
            // serialized so a Jackson failure never masks the auth outcome.
        }
    }

    private String currentPath(HttpServletRequest request) {
        return request.getRequestURI(); // instance = path without query string
    }
}
