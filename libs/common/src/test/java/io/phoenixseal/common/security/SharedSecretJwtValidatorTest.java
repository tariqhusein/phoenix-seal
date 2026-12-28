package io.phoenixseal.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link SharedSecretJwtValidator}. */
class SharedSecretJwtValidatorTest {

  private static final String SECRET = "test-shared-secret";
  private static final ObjectMapper MAPPER = new ObjectMapper();

  @Test
  void blankOrMissingSecretIsNotConfiguredAndFailsClosed() {
    SharedSecretJwtValidator blank = new SharedSecretJwtValidator("   ");
    SharedSecretJwtValidator missing = new SharedSecretJwtValidator(null);

    assertThat(blank.isConfigured()).isFalse();
    assertThat(missing.isConfigured()).isFalse();
    assertThatThrownBy(() -> blank.validate("some.token.value"))
        .isInstanceOf(SharedSecretJwtException.class)
        .hasMessage("shared secret is not configured");
  }

  @Test
  void configuredSecretReportsConfigured() {
    assertThat(new SharedSecretJwtValidator(SECRET).isConfigured()).isTrue();
  }

  @Test
  void validateRejectsMissingAndMalformedTokens() {
    SharedSecretJwtValidator validator = new SharedSecretJwtValidator(SECRET);

    assertThatThrownBy(() -> validator.validate(null))
        .isInstanceOf(SharedSecretJwtException.class)
        .hasMessage("missing token");
    assertThatThrownBy(() -> validator.validate("   "))
        .isInstanceOf(SharedSecretJwtException.class)
        .hasMessage("missing token");
    assertThatThrownBy(() -> validator.validate("not-a-jwt"))
        .isInstanceOf(SharedSecretJwtException.class)
        .hasMessage("malformed token");
    assertThatThrownBy(() -> validator.validate("a.b"))
        .isInstanceOf(SharedSecretJwtException.class)
        .hasMessage("malformed token");
  }

  @Test
  void validateRejectsInvalidSignature() throws Exception {
    SharedSecretJwtValidator validator = new SharedSecretJwtValidator(SECRET);
    String token = token(validClaims(), "other-secret");

    assertThatThrownBy(() -> validator.validate(token))
        .isInstanceOf(SharedSecretJwtException.class)
        .hasMessage("invalid signature");
  }

  @Test
  void validateRejectsWrongIssuer() throws Exception {
    SharedSecretJwtValidator validator = new SharedSecretJwtValidator(SECRET);
    Map<String, Object> claims = validClaims();
    claims.put("iss", "someone-else");

    assertThatThrownBy(() -> validator.validate(token(claims, SECRET)))
        .isInstanceOf(SharedSecretJwtException.class)
        .hasMessage("wrong issuer");
  }

  @Test
  void validateRejectsExpiredAndMissingExpiry() throws Exception {
    SharedSecretJwtValidator validator = new SharedSecretJwtValidator(SECRET);
    Map<String, Object> expired = validClaims();
    expired.put("exp", System.currentTimeMillis() / 1000L - 60);
    Map<String, Object> noExpiry = validClaims();
    noExpiry.remove("exp");

    assertThatThrownBy(() -> validator.validate(token(expired, SECRET)))
        .isInstanceOf(SharedSecretJwtException.class)
        .hasMessage("token expired");
    assertThatThrownBy(() -> validator.validate(token(noExpiry, SECRET)))
        .isInstanceOf(SharedSecretJwtException.class)
        .hasMessage("token expired");
  }

  @Test
  void validateRejectsMissingIdentityClaims() throws Exception {
    SharedSecretJwtValidator validator = new SharedSecretJwtValidator(SECRET);
    Map<String, Object> noSub = validClaims();
    noSub.remove("sub");
    Map<String, Object> blankDevice = validClaims();
    blankDevice.put("dev", " ");

    assertThatThrownBy(() -> validator.validate(token(noSub, SECRET)))
        .isInstanceOf(SharedSecretJwtException.class)
        .hasMessage("missing claims");
    assertThatThrownBy(() -> validator.validate(token(blankDevice, SECRET)))
        .isInstanceOf(SharedSecretJwtException.class)
        .hasMessage("missing claims");
  }

  @Test
  void validateWrapsMalformedPayloadAsMalformedToken() throws Exception {
    SharedSecretJwtValidator validator = new SharedSecretJwtValidator(SECRET);
    String header = base64Url("{\"alg\":\"HS256\",\"typ\":\"JWT\"}");
    String payload = base64Url("not-json");
    String token = header + "." + payload + "." + sign(header + "." + payload, SECRET);

    assertThatThrownBy(() -> validator.validate(token))
        .isInstanceOf(SharedSecretJwtException.class)
        .hasMessage("malformed token");
  }

  @Test
  void validateReturnsClaimsForValidToken() throws Exception {
    SharedSecretJwtValidator validator = new SharedSecretJwtValidator(SECRET);
    Map<String, Object> claims = validClaims();

    SharedSecretJwtClaims result = validator.validate(token(claims, SECRET));

    assertThat(result.sub()).isEqualTo("11111111-1111-4111-8111-111111111111");
    assertThat(result.device()).isEqualTo("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
  }

  private static Map<String, Object> validClaims() {
    Map<String, Object> claims = new HashMap<>();
    claims.put("iss", "phoenixseal-dev");
    claims.put("sub", "11111111-1111-4111-8111-111111111111");
    claims.put("dev", "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    claims.put("exp", System.currentTimeMillis() / 1000L + 3600);
    return claims;
  }

  private static String token(Map<String, Object> claims, String secret) throws Exception {
    String header = base64Url("{\"alg\":\"HS256\",\"typ\":\"JWT\"}");
    String payload = base64Url(MAPPER.writeValueAsString(claims));
    String signingInput = header + "." + payload;
    return signingInput + "." + sign(signingInput, secret);
  }

  private static String sign(String signingInput, String secret) throws Exception {
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(mac.doFinal(signingInput.getBytes(StandardCharsets.UTF_8)));
  }

  private static String base64Url(String value) {
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(value.getBytes(StandardCharsets.UTF_8));
  }
}
