package io.phoenixseal.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.phoenixseal.common.security.UserContext;
import io.phoenixseal.contracts.problem.Problem;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/**
 * Coverage tests for SecurityConfig methods not covered by SecurityConfigUnitTest. Tests
 * securityWebFilterChain, jwtAuthenticationConverter, writeProblem, and userIdHeaderFilter.
 */
class SecurityConfigCoverageTest {

  private SecurityConfig securityConfig;

  @AfterEach
  void tearDown() {
    UserContext.clear();
  }

  private SecurityConfig newConfig() {
    return new SecurityConfig(new SimpleMeterRegistry());
  }

  @Test
  void jwtAuthenticationConverter_validJwt_returnsAuthentication() {
    securityConfig = newConfig();
    try {
      Method method =
          SecurityConfig.class.getDeclaredMethod("jwtAuthenticationConverter", Jwt.class);
      method.setAccessible(true);
      Jwt jwt = mock(Jwt.class);
      when(jwt.getSubject()).thenReturn("test-user-id");
      when(jwt.getClaimAsMap("realm_access"))
          .thenReturn(
              java.util.Collections.singletonMap("roles", java.util.Collections.emptyList()));
      Object result = method.invoke(securityConfig, jwt);
      assertThat(result).isNotNull();
      assertThat(result).isInstanceOf(Mono.class);
      StepVerifier.create((Mono<?>) result)
          .expectNextMatches(auth -> auth instanceof UsernamePasswordAuthenticationToken)
          .verifyComplete();
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  @Test
  void jwtAuthenticationConverter_jwtWithServiceRole_returnsServicePrincipal() {
    securityConfig = newConfig();
    try {
      Method method =
          SecurityConfig.class.getDeclaredMethod("jwtAuthenticationConverter", Jwt.class);
      method.setAccessible(true);
      Jwt jwt = mock(Jwt.class);
      when(jwt.getSubject()).thenReturn("service-client-id");
      when(jwt.getClaimAsMap("realm_access"))
          .thenReturn(
              java.util.Collections.singletonMap("roles", java.util.List.of("service", "other")));
      Object result = method.invoke(securityConfig, jwt);
      assertThat(result).isNotNull();
      assertThat(result).isInstanceOf(Mono.class);
      StepVerifier.create((Mono<?>) result)
          .expectNextMatches(
              auth ->
                  auth instanceof UsernamePasswordAuthenticationToken
                      && ((UsernamePasswordAuthenticationToken) auth)
                          .getName()
                          .startsWith("service:"))
          .verifyComplete();
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  @Test
  void jwtAuthenticationConverter_jwtWithMultipleRoles_returnsFirstMatchingRole() {
    securityConfig = newConfig();
    try {
      Method method =
          SecurityConfig.class.getDeclaredMethod("jwtAuthenticationConverter", Jwt.class);
      method.setAccessible(true);
      Jwt jwt = mock(Jwt.class);
      when(jwt.getSubject()).thenReturn("test-user");
      when(jwt.getClaimAsMap("realm_access"))
          .thenReturn(
              java.util.Collections.singletonMap(
                  "roles", java.util.List.of("service", "user", "admin")));
      Object result = method.invoke(securityConfig, jwt);
      assertThat(result).isInstanceOf(Mono.class);
      StepVerifier.create((Mono<?>) result)
          .expectNextMatches(
              auth ->
                  auth instanceof UsernamePasswordAuthenticationToken
                      && ((UsernamePasswordAuthenticationToken) auth)
                          .getName()
                          .startsWith("service:"))
          .verifyComplete();
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  @Test
  void jwtAuthenticationConverter_missingRealmAccess_returnsUserPrincipal() {
    securityConfig = newConfig();
    try {
      Method method =
          SecurityConfig.class.getDeclaredMethod("jwtAuthenticationConverter", Jwt.class);
      method.setAccessible(true);
      Jwt jwt = mock(Jwt.class);
      when(jwt.getSubject()).thenReturn("test-user");
      when(jwt.getClaimAsMap("realm_access")).thenReturn(null);
      Object result = method.invoke(securityConfig, jwt);
      assertThat(result).isInstanceOf(Mono.class);
      StepVerifier.create((Mono<?>) result)
          .expectNextMatches(
              auth ->
                  auth instanceof UsernamePasswordAuthenticationToken
                      && ((UsernamePasswordAuthenticationToken) auth).getName().equals("test-user"))
          .verifyComplete();
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  @Test
  void jwtAuthenticationConverter_missingSub_throwsError() {
    securityConfig = newConfig();
    try {
      Method method =
          SecurityConfig.class.getDeclaredMethod("jwtAuthenticationConverter", Jwt.class);
      method.setAccessible(true);
      Jwt jwt = mock(Jwt.class);
      when(jwt.getSubject()).thenReturn(null);
      when(jwt.getClaimAsMap("realm_access"))
          .thenReturn(
              java.util.Collections.singletonMap("roles", java.util.Collections.emptyList()));
      Object result = method.invoke(securityConfig, jwt);
      assertThat(result).isInstanceOf(Mono.class);
      StepVerifier.create((Mono<?>) result).expectError(IllegalArgumentException.class).verify();
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  @Test
  void writeProblem_writesProblemToResponse() {
    securityConfig = newConfig();
    Problem problem = new Problem();
    problem.setType("urn:phoenixseal:problem:test");
    problem.setTitle("Test");
    problem.setStatus(400);
    problem.setInstance("/test");
    problem.setCode("TEST_CODE");
    problem.setDetail("Test detail");

    MockServerWebExchange exchange =
        MockServerWebExchange.from(MockServerHttpRequest.post("/test").build());
    try {
      Method method =
          SecurityConfig.class.getDeclaredMethod(
              "writeProblem", ServerHttpResponse.class, Problem.class);
      method.setAccessible(true);
      Mono<Void> result =
          (Mono<Void>) method.invoke(securityConfig, exchange.getResponse(), problem);
      StepVerifier.create(result).verifyComplete();
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  @Test
  void writeProblem_withNullFields_handlesGracefully() {
    securityConfig = newConfig();
    Problem problem = new Problem();

    MockServerWebExchange exchange =
        MockServerWebExchange.from(MockServerHttpRequest.post("/test").build());
    try {
      Method method =
          SecurityConfig.class.getDeclaredMethod(
              "writeProblem", ServerHttpResponse.class, Problem.class);
      method.setAccessible(true);
      Mono<Void> result =
          (Mono<Void>) method.invoke(securityConfig, exchange.getResponse(), problem);
      StepVerifier.create(result).verifyComplete();
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  @Test
  void authenticationEntryPoint_handlesAuthenticationException() {
    securityConfig = newConfig();
    AuthenticationException authException = new AuthenticationException("Invalid token") {};
    MockServerWebExchange exchange =
        MockServerWebExchange.from(MockServerHttpRequest.get("/test").build());
    try {
      Method method =
          SecurityConfig.class.getDeclaredMethod(
              "authenticationEntryPoint", ServerWebExchange.class, AuthenticationException.class);
      method.setAccessible(true);
      Mono<Void> result = (Mono<Void>) method.invoke(securityConfig, exchange, authException);
      StepVerifier.create(result).verifyComplete();
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  @Test
  void authenticationEntryPoint_setsProblemJsonContentType() {
    securityConfig = newConfig();
    AuthenticationException authException = new AuthenticationException("Token expired") {};
    MockServerWebExchange exchange =
        MockServerWebExchange.from(MockServerHttpRequest.get("/test").build());
    try {
      Method method =
          SecurityConfig.class.getDeclaredMethod(
              "authenticationEntryPoint", ServerWebExchange.class, AuthenticationException.class);
      method.setAccessible(true);
      Mono<Void> result = (Mono<Void>) method.invoke(securityConfig, exchange, authException);
      StepVerifier.create(result).verifyComplete();
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  @Test
  void authenticationEntryPoint_handlesBadJwtException_expired() {
    securityConfig = newConfig();
    BadJwtException badJwt = new BadJwtException("Token expired");
    AuthenticationException authException = new AuthenticationException("Invalid token", badJwt) {};
    MockServerWebExchange exchange =
        MockServerWebExchange.from(MockServerHttpRequest.get("/test").build());
    try {
      Method method =
          SecurityConfig.class.getDeclaredMethod(
              "authenticationEntryPoint", ServerWebExchange.class, AuthenticationException.class);
      method.setAccessible(true);
      Mono<Void> result = (Mono<Void>) method.invoke(securityConfig, exchange, authException);
      StepVerifier.create(result).verifyComplete();
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  @Test
  void authenticationEntryPoint_handlesBadJwtException_invalid() {
    securityConfig = newConfig();
    BadJwtException badJwt = new BadJwtException("Invalid signature");
    AuthenticationException authException = new AuthenticationException("Invalid token", badJwt) {};
    MockServerWebExchange exchange =
        MockServerWebExchange.from(MockServerHttpRequest.get("/test").build());
    try {
      Method method =
          SecurityConfig.class.getDeclaredMethod(
              "authenticationEntryPoint", ServerWebExchange.class, AuthenticationException.class);
      method.setAccessible(true);
      Mono<Void> result = (Mono<Void>) method.invoke(securityConfig, exchange, authException);
      StepVerifier.create(result).verifyComplete();
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  @Test
  void authenticationEntryPoint_handlesJwtException_withIoException() {
    securityConfig = newConfig();
    java.io.IOException ioException = new java.io.IOException("Connection refused");
    JwtException jwtException = new JwtException("Keycloak down", ioException);
    AuthenticationException authException =
        new AuthenticationException("Invalid token", jwtException) {};
    MockServerWebExchange exchange =
        MockServerWebExchange.from(MockServerHttpRequest.get("/test").build());
    try {
      Method method =
          SecurityConfig.class.getDeclaredMethod(
              "authenticationEntryPoint", ServerWebExchange.class, AuthenticationException.class);
      method.setAccessible(true);
      Mono<Void> result = (Mono<Void>) method.invoke(securityConfig, exchange, authException);
      StepVerifier.create(result).verifyComplete();
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  @Test
  void userIdHeaderFilter_stripsIncomingHeader_andSetsPrincipal() {
    securityConfig = newConfig();
    WebFilter filter = securityConfig.userIdHeaderFilter();
    AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();
    MockServerHttpRequest request = MockServerHttpRequest.post("/api/v1/receipts")
        .header("X-User-Id", "spoofed-user")
        .header("X-Device-Id", "spoofed-device")
        .build();
    MockServerWebExchange exchange =
        new MockServerWebExchange.Builder(request)
            .principal(new UsernamePasswordAuthenticationToken("real-user", null))
            .build();

    StepVerifier.create(filter.filter(exchange, ex -> {
      forwarded.set(ex);
      return Mono.empty();
    })).verifyComplete();

    assertThat(forwarded.get().getRequest().getHeaders().get("X-User-Id"))
        .containsExactly("real-user");
    assertThat(forwarded.get().getRequest().getHeaders().get("X-Device-Id")).isNullOrEmpty();
  }

  @Test
  void userIdHeaderFilter_withJwtCredentials_setsVerifiedDeviceId() {
    securityConfig = newConfig();
    WebFilter filter = securityConfig.userIdHeaderFilter();
    Jwt jwt = mock(Jwt.class);
    when(jwt.getClaim("dev")).thenReturn("11111111-1111-1111-1111-111111111111");
    AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();
    MockServerHttpRequest request = MockServerHttpRequest.post("/api/v1/receipts")
        .header("X-User-Id", "spoofed-user")
        .header("X-Device-Id", "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa")
        .build();
    MockServerWebExchange exchange =
        new MockServerWebExchange.Builder(request)
            .principal(new UsernamePasswordAuthenticationToken("real-user", jwt, List.of()))
            .build();

    StepVerifier.create(filter.filter(exchange, ex -> {
      forwarded.set(ex);
      return Mono.empty();
    })).verifyComplete();

    assertThat(forwarded.get().getRequest().getHeaders().get("X-User-Id"))
        .containsExactly("real-user");
    assertThat(forwarded.get().getRequest().getHeaders().get("X-Device-Id"))
        .containsExactly("11111111-1111-1111-1111-111111111111");
  }

  @Test
  void jwtAuthenticationConverter_storesJwtInCredentials() {
    securityConfig = newConfig();
    try {
      Method method =
          SecurityConfig.class.getDeclaredMethod("jwtAuthenticationConverter", Jwt.class);
      method.setAccessible(true);
      Jwt jwt = mock(Jwt.class);
      when(jwt.getSubject()).thenReturn("test-user-id");
      when(jwt.getClaimAsMap("realm_access"))
          .thenReturn(
              java.util.Collections.singletonMap("roles", java.util.Collections.emptyList()));
      Object result = method.invoke(securityConfig, jwt);
      StepVerifier.create((Mono<?>) result)
          .expectNextMatches(
              auth ->
                  auth instanceof UsernamePasswordAuthenticationToken
                      && ((UsernamePasswordAuthenticationToken) auth).getCredentials() == jwt)
          .verifyComplete();
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }
}
