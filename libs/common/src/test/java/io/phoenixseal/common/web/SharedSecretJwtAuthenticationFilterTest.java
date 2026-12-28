package io.phoenixseal.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.phoenixseal.common.security.SharedSecretJwtValidator;
import jakarta.servlet.FilterChain;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** Unit tests for {@link SharedSecretJwtAuthenticationFilter}. */
class SharedSecretJwtAuthenticationFilterTest {

  private static final String SECRET = "test-shared-secret";
  private static final String USER_ID = "11111111-1111-4111-8111-111111111111";
  private static final String DEVICE_ID = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
  private static final ObjectMapper MAPPER = new ObjectMapper();

  @Test
  void unconfiguredFilterCopiesGatewayIdentityHeaders() throws Exception {
    SharedSecretJwtAuthenticationFilter filter = filterWithSecret("");
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/me");
    request.addHeader("X-User-Id", USER_ID);
    request.addHeader("X-Device-Id", DEVICE_ID);
    MockHttpServletResponse response = new MockHttpServletResponse();
    AtomicBoolean chainCalled = new AtomicBoolean();
    FilterChain chain =
        (req, res) -> {
          chainCalled.set(true);
          assertThat(req.getAttribute("phoenixseal.sub")).isEqualTo(USER_ID);
          assertThat(req.getAttribute("phoenixseal.device")).isEqualTo(DEVICE_ID);
        };

    filter.doFilterInternal(request, response, chain);

    assertThat(chainCalled).isTrue();
    assertThat(response.getStatus()).isEqualTo(200);
  }

  @Test
  void unconfiguredFilterIgnoresBlankHeadersAndKeepsExistingAttributes() throws Exception {
    SharedSecretJwtAuthenticationFilter filter = filterWithSecret("");
    MockHttpServletRequest blankRequest = new MockHttpServletRequest("GET", "/api/v1/me");
    blankRequest.addHeader("X-User-Id", "  ");
    blankRequest.addHeader("X-Device-Id", "");
    AtomicBoolean blankChainCalled = new AtomicBoolean();
    filter.doFilterInternal(
        blankRequest,
        new MockHttpServletResponse(),
        (req, res) -> {
          blankChainCalled.set(true);
          assertThat(req.getAttribute("phoenixseal.sub")).isNull();
          assertThat(req.getAttribute("phoenixseal.device")).isNull();
        });
    assertThat(blankChainCalled).isTrue();

    MockHttpServletRequest existingRequest = new MockHttpServletRequest("GET", "/api/v1/me");
    existingRequest.setAttribute("phoenixseal.sub", "existing-sub");
    existingRequest.setAttribute("phoenixseal.device", "existing-device");
    existingRequest.addHeader("X-User-Id", USER_ID);
    existingRequest.addHeader("X-Device-Id", DEVICE_ID);
    filter.doFilterInternal(
        existingRequest,
        new MockHttpServletResponse(),
        (req, res) -> {
          assertThat(req.getAttribute("phoenixseal.sub")).isEqualTo("existing-sub");
          assertThat(req.getAttribute("phoenixseal.device")).isEqualTo("existing-device");
        });
  }

  @Test
  void configuredFilterAcceptsValidBearerToken() throws Exception {
    SharedSecretJwtAuthenticationFilter filter = filterWithSecret(SECRET);
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/me");
    request.addHeader("Authorization", "Bearer " + validToken(USER_ID, DEVICE_ID));
    MockHttpServletResponse response = new MockHttpServletResponse();
    AtomicBoolean chainCalled = new AtomicBoolean();
    FilterChain chain =
        (req, res) -> {
          chainCalled.set(true);
          assertThat(req.getAttribute("phoenixseal.sub")).isEqualTo(UUID.fromString(USER_ID));
          assertThat(req.getAttribute("phoenixseal.device")).isEqualTo(UUID.fromString(DEVICE_ID));
        };

    filter.doFilterInternal(request, response, chain);

    assertThat(chainCalled).isTrue();
    assertThat(response.getStatus()).isEqualTo(200);
  }

  @Test
  void configuredFilterRejectsMissingOrNonBearerAuthorization() throws Exception {
    SharedSecretJwtAuthenticationFilter filter = filterWithSecret(SECRET);
    MockHttpServletRequest missing = new MockHttpServletRequest("GET", "/api/v1/me");
    MockHttpServletResponse missingResponse = new MockHttpServletResponse();
    AtomicBoolean missingChainCalled = new AtomicBoolean();

    filter.doFilterInternal(
        missing, missingResponse, (req, res) -> missingChainCalled.set(true));

    assertThat(missingChainCalled).isFalse();
    assertThat(missingResponse.getStatus()).isEqualTo(401);
    assertThat(missingResponse.getHeader("WWW-Authenticate")).isEqualTo("Bearer");
    assertThat(missingResponse.getContentType()).startsWith("application/problem+json");
    assertThat(missingResponse.getContentAsString())
        .contains("\"status\":401")
        .contains("missing bearer token");

    MockHttpServletRequest basic = new MockHttpServletRequest("GET", "/api/v1/me");
    basic.addHeader("Authorization", "Basic abc");
    MockHttpServletResponse basicResponse = new MockHttpServletResponse();
    filter.doFilterInternal(basic, basicResponse, (req, res) -> {});
    assertThat(basicResponse.getStatus()).isEqualTo(401);
  }

  @Test
  void configuredFilterRejectsInvalidToken() throws Exception {
    SharedSecretJwtAuthenticationFilter filter = filterWithSecret(SECRET);
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/me");
    request.addHeader("Authorization", "Bearer not-a-valid-token");
    MockHttpServletResponse response = new MockHttpServletResponse();
    AtomicBoolean chainCalled = new AtomicBoolean();

    filter.doFilterInternal(request, response, (req, res) -> chainCalled.set(true));

    assertThat(chainCalled).isFalse();
    assertThat(response.getStatus()).isEqualTo(401);
    assertThat(response.getContentAsString()).contains("malformed token");
  }

  @Test
  void configuredFilterRejectsNonUuidIdentityClaims() throws Exception {
    SharedSecretJwtAuthenticationFilter filter = filterWithSecret(SECRET);
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/me");
    request.addHeader("Authorization", "Bearer " + validToken("not-a-uuid", "also-not-a-uuid"));
    MockHttpServletResponse response = new MockHttpServletResponse();
    AtomicBoolean chainCalled = new AtomicBoolean();

    filter.doFilterInternal(request, response, (req, res) -> chainCalled.set(true));

    assertThat(chainCalled).isFalse();
    assertThat(response.getStatus()).isEqualTo(401);
    assertThat(response.getContentAsString()).contains("invalid identity claims");
  }

  @Test
  void nonApiPathsAreNotFiltered() throws Exception {
    SharedSecretJwtAuthenticationFilter filter = filterWithSecret(SECRET);
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/actuator/health");
    MockHttpServletResponse response = new MockHttpServletResponse();
    AtomicBoolean chainCalled = new AtomicBoolean();

    filter.doFilter(request, response, (req, res) -> chainCalled.set(true));

    assertThat(chainCalled).isTrue();
    assertThat(response.getStatus()).isEqualTo(200);
  }

  private static SharedSecretJwtAuthenticationFilter filterWithSecret(String secret) {
    return new SharedSecretJwtAuthenticationFilter(new SharedSecretJwtValidator(secret));
  }

  private static String validToken(String sub, String dev) throws Exception {
    String header =
        Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
    Map<String, Object> claims =
        Map.of(
            "iss", "phoenixseal-dev",
            "sub", sub,
            "dev", dev,
            "exp", System.currentTimeMillis() / 1000L + 3600);
    String payload =
        Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(MAPPER.writeValueAsString(claims).getBytes(StandardCharsets.UTF_8));
    String signingInput = header + "." + payload;
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    String signature =
        Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(mac.doFinal(signingInput.getBytes(StandardCharsets.UTF_8)));
    return signingInput + "." + signature;
  }
}
