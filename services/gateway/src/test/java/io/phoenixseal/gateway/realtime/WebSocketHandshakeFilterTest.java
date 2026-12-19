package io.phoenixseal.gateway.realtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.phoenixseal.gateway.SecurityConfig;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

class WebSocketHandshakeFilterTest {

  private static final String TOKEN = "signed.jwt.token";
  private static final String USER_ID = "11111111-1111-1111-1111-111111111111";
  private static final String DEVICE_ID = "22222222-2222-2222-2222-222222222222";

  @Test
  void validHandshakeValidatesBeforeCallingUpgradeAndStoresAttributes() {
    SecurityConfig security = mock(SecurityConfig.class);
    when(security.validateWebSocketToken(org.mockito.ArgumentMatchers.any(), eq(TOKEN)))
        .thenReturn(
            Mono.just(
                new SecurityConfig.WsAuthResult(
                    USER_ID, DEVICE_ID, Instant.now().plusSeconds(120))));
    WebSocketHandshakeFilter filter =
        new WebSocketHandshakeFilter(
            security,
            new ConnectionRateLimiter(10, 60, new SimpleMeterRegistry()),
            new ObjectMapper());
    MockServerWebExchange exchange = exchangeWithBearer();
    AtomicBoolean chainCalled = new AtomicBoolean();
    WebFilterChain chain =
        ignored -> {
          chainCalled.set(true);
          return Mono.empty();
        };

    filter.filter(exchange, chain).block();

    assertTrue(chainCalled.get());
    assertEquals(TOKEN, exchange.getAttributes().get("ws_token"));
    assertEquals(USER_ID, exchange.getAttributes().get("ws_user_id"));
    assertEquals(DEVICE_ID, exchange.getAttributes().get("ws_device_id"));
    assertTrue(exchange.getAttributes().get("ws_exp") instanceof Instant);
  }

  @Test
  void missingBearerIsRejectedBeforeValidation() {
    SecurityConfig security = mock(SecurityConfig.class);
    WebSocketHandshakeFilter filter =
        new WebSocketHandshakeFilter(
            security,
            new ConnectionRateLimiter(10, 60, new SimpleMeterRegistry()),
            new ObjectMapper());
    MockServerWebExchange exchange =
        MockServerWebExchange.from(MockServerHttpRequest.get("/ws").build());

    filter.filter(exchange, ignored -> Mono.error(new AssertionError("upgrade called"))).block();

    assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    assertTrue(
        exchange
            .getResponse()
            .getHeaders()
            .getFirst(HttpHeaders.CONTENT_TYPE)
            .startsWith("application/problem+json"));
    verify(security, org.mockito.Mockito.never())
        .validateWebSocketToken(
            org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString());
  }

  @Test
  void expiredTokenReturnsUnauthorizedAndRetryAfter() {
    SecurityConfig security = mock(SecurityConfig.class);
    SecurityConfig.WsAuthException expired =
        new SecurityConfig.WsAuthException(
            "TOKEN_EXPIRED", "Access token expired", HttpStatus.UNAUTHORIZED);
    expired.setRetryAfter(60);
    when(security.validateWebSocketToken(org.mockito.ArgumentMatchers.any(), eq(TOKEN)))
        .thenReturn(Mono.error(expired));
    WebSocketHandshakeFilter filter =
        new WebSocketHandshakeFilter(
            security,
            new ConnectionRateLimiter(10, 60, new SimpleMeterRegistry()),
            new ObjectMapper());
    MockServerWebExchange exchange = exchangeWithBearer();

    filter.filter(exchange, ignored -> Mono.error(new AssertionError("upgrade called"))).block();

    assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    assertEquals("60", exchange.getResponse().getHeaders().getFirst("Retry-After"));
    assertTrue(exchange.getResponse().getBodyAsString().block().contains("TOKEN_EXPIRED"));
  }

  @Test
  void rateLimitedHandshakeReturns429WithoutCallingChain() {
    SecurityConfig security = mock(SecurityConfig.class);
    when(security.validateWebSocketToken(org.mockito.ArgumentMatchers.any(), eq(TOKEN)))
        .thenReturn(
            Mono.just(
                new SecurityConfig.WsAuthResult(
                    USER_ID, DEVICE_ID, Instant.now().plusSeconds(120))));
    ConnectionRateLimiter limiter = new ConnectionRateLimiter(1, 60, new SimpleMeterRegistry());
    limiter.tryAcquire(USER_ID, DEVICE_ID);
    WebSocketHandshakeFilter filter =
        new WebSocketHandshakeFilter(security, limiter, new ObjectMapper());
    MockServerWebExchange exchange = exchangeWithBearer();
    AtomicBoolean chainCalled = new AtomicBoolean();

    filter
        .filter(
            exchange,
            ignored -> {
              chainCalled.set(true);
              return Mono.empty();
            })
        .block();

    assertFalse(chainCalled.get());
    assertEquals(HttpStatus.TOO_MANY_REQUESTS, exchange.getResponse().getStatusCode());
    assertTrue(Integer.parseInt(exchange.getResponse().getHeaders().getFirst("Retry-After")) > 0);
    verify(security).validateWebSocketToken(org.mockito.ArgumentMatchers.any(), eq(TOKEN));
  }

  private MockServerWebExchange exchangeWithBearer() {
    return MockServerWebExchange.from(
        MockServerHttpRequest.get("/ws")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN)
            .build());
  }
}
