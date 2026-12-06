package io.phoenixseal.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.phoenixseal.common.security.SharedSecretJwtException;
import io.phoenixseal.common.security.SharedSecretJwtValidator;
import io.phoenixseal.contracts.problem.Problem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

class GatewaySharedSecretJwtFilterTest {

  private GatewaySharedSecretJwtFilter filter;
  private MockServerWebExchange exchange;
  private ServerHttpResponse response;
  private WebFilterChain chain;

  @BeforeEach
  void setUp() {
    filter = new GatewaySharedSecretJwtFilter("test-secret");
  }

  @Test
  void filterSkipsNonApiPaths() {
    exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/health").build());
    chain = mock(WebFilterChain.class);
    when(chain.filter(exchange)).thenReturn(Mono.empty());

    StepVerifier.create(filter.filter(exchange, chain))
        .verifyComplete();

    verify(chain).filter(exchange);
  }

  @Test
  void filterRejectsMissingAuthorizationHeader() {
    exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/v1/test").build());
    chain = mock(WebFilterChain.class);
    when(chain.filter(exchange)).thenReturn(Mono.empty());

    StepVerifier.create(filter.filter(exchange, chain))
        .verifyComplete();

    // Verify the response was set to 401
    assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    assertThat(exchange.getResponse().getHeaders().getFirst("WWW-Authenticate"))
        .isEqualTo("Bearer");
    assertThat(exchange.getResponse().getHeaders().getContentType())
        .isEqualTo(MediaType.parseMediaType("application/problem+json"));
  }

  @Test
  void filterRejectsNonBearerAuthorizationHeader() {
    exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/v1/test")
            .header("Authorization", "Basic abc")
            .build());
    chain = mock(WebFilterChain.class);
    when(chain.filter(exchange)).thenReturn(Mono.empty());

    StepVerifier.create(filter.filter(exchange, chain))
        .verifyComplete();

    assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    assertThat(exchange.getResponse().getHeaders().getFirst("WWW-Authenticate"))
        .isEqualTo("Bearer");
  }

  @Test
  void filterRejectsInvalidToken() {
    exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/v1/test")
            .header("Authorization", "Bearer invalid.token")
            .build());
    chain = mock(WebFilterChain.class);
    when(chain.filter(exchange)).thenReturn(Mono.empty());

    StepVerifier.create(filter.filter(exchange, chain))
        .verifyComplete();

    assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    assertThat(exchange.getResponse().getHeaders().getFirst("WWW-Authenticate"))
        .isEqualTo("Bearer");
  }

  @Test
  void filterAllowsValidToken() {
    // Create a valid token with the test secret
    String validToken = createValidToken("test-secret", "user123", "device456");
    exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/v1/test")
            .header("Authorization", "Bearer " + validToken)
            .build());
    chain = mock(WebFilterChain.class);
    when(chain.filter(exchange)).thenReturn(Mono.empty());

    StepVerifier.create(filter.filter(exchange, chain))
        .verifyComplete();

    verify(chain).filter(exchange);
    assertThat(exchange.getResponse().getStatusCode()).isNull(); // Not modified
  }

  private String createValidToken(String secret, String sub, String dev) {
    try {
      javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
      mac.init(new javax.crypto.spec.SecretKeySpec(secret.getBytes(), "HmacSHA256"));
      String header = base64Url("{\"alg\":\"HS256\",\"typ\":\"JWT\"}");
      long exp = System.currentTimeMillis() / 1000 + 3600;
      String payload = base64Url("{\"sub\":\"" + sub + "\",\"dev\":\"" + dev
          + "\",\"iss\":\"phoenixseal-dev\",\"exp\":" + exp + "}");
      byte[] sig = mac.doFinal((header + "." + payload).getBytes());
      return header + "." + payload + "." + base64Url(sig);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private String base64Url(byte[] bytes) {
    return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  private String base64Url(String s) {
    return base64Url(s.getBytes());
  }
}