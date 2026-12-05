package io.phoenixseal.key;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.phoenixseal.common.security.SharedSecretJwtClaims;
import io.phoenixseal.common.security.SharedSecretJwtException;
import io.phoenixseal.common.security.SharedSecretJwtValidator;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link SharedSecretJwtValidator} (HS256 signature, issuer/expiry/claims
 * validation, base64url canonicalization). No Testcontainers needed.
 */
class SharedSecretJwtValidatorTest {

  private static final String SECRET = "test-secret";

  private SharedSecretJwtValidator validator() {
    return new SharedSecretJwtValidator(SECRET);
  }

  private static String b64url(byte[] bytes) {
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  private static String b64url(String s) {
    return b64url(s.getBytes(StandardCharsets.UTF_8));
  }

  private String sign(String payload) throws Exception {
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    String header = b64url("{\"alg\":\"HS256\",\"typ\":\"JWT\"}");
    String payloadB64 = b64url(payload.getBytes(StandardCharsets.UTF_8));
    byte[] sig = mac.doFinal((header + "." + payloadB64).getBytes(StandardCharsets.UTF_8));
    return header + "." + payloadB64 + "." + b64url(sig);
  }

  private static String validPayload(String sub, String deviceId, long exp) {
    return "{\"sub\":\""
        + sub
        + "\",\"dev\":\""
        + deviceId
        + "\",\"iss\":\"phoenixseal-dev\",\"exp\":"
        + exp
        + "}";
  }

  @Test
  void validTokenReturnsClaims() throws Exception {
    long exp = Instant.now().getEpochSecond() + 3600;
    String token = sign(validPayload("user-1", "device-1", exp));
    SharedSecretJwtClaims claims = validator().validate(token);
    assertThat(claims.sub()).isEqualTo("user-1");
    assertThat(claims.device()).isEqualTo("device-1");
  }

  @Test
  void badSignatureIs401() throws Exception {
    long exp = Instant.now().getEpochSecond() + 3600;
    String payload = validPayload("user-1", "device-1", exp);
    String header = b64url("{\"alg\":\"HS256\",\"typ\":\"JWT\"}");
    String token = header + "." + payload + "." + b64url(new byte[32]); // wrong signature
    assertThatThrownBy(() -> validator().validate(token))
        .isInstanceOf(SharedSecretJwtException.class)
        .extracting(throwable -> ((SharedSecretJwtException) throwable).getStatus())
        .isEqualTo(401);
  }

  @Test
  void wrongIssuerIs401() throws Exception {
    long exp = Instant.now().getEpochSecond() + 3600;
    String payload =
        "{\"sub\":\"user-1\",\"dev\":\"device-1\",\"iss\":\"wrong-issuer\",\"exp\":" + exp + "}";
    String token = sign(payload);
    assertThatThrownBy(() -> validator().validate(token))
        .isInstanceOf(SharedSecretJwtException.class)
        .extracting(throwable -> ((SharedSecretJwtException) throwable).getStatus())
        .isEqualTo(401);
  }

  @Test
  void expiredTokenIs401() throws Exception {
    long exp = Instant.now().getEpochSecond() - 3600;
    String token = sign(validPayload("user-1", "device-1", exp));
    assertThatThrownBy(() -> validator().validate(token))
        .isInstanceOf(SharedSecretJwtException.class)
        .extracting(throwable -> ((SharedSecretJwtException) throwable).getStatus())
        .isEqualTo(401);
  }

  @Test
  void missingSubOrDeviceIs401() throws Exception {
    long exp = Instant.now().getEpochSecond() + 3600;
    String noSub = "{\"dev\":\"device-1\",\"iss\":\"phoenixseal-dev\",\"exp\":" + exp + "}";
    String noDevice = "{\"sub\":\"user-1\",\"iss\":\"phoenixseal-dev\",\"exp\":" + exp + "}";
    assertThatThrownBy(() -> validator().validate(sign(noSub)))
        .isInstanceOf(SharedSecretJwtException.class)
        .extracting(throwable -> ((SharedSecretJwtException) throwable).getStatus())
        .isEqualTo(401);
    assertThatThrownBy(() -> validator().validate(sign(noDevice)))
        .isInstanceOf(SharedSecretJwtException.class)
        .extracting(throwable -> ((SharedSecretJwtException) throwable).getStatus())
        .isEqualTo(401);
  }

  @Test
  void nonMapClaimsIs401() throws Exception {
    // Payload is a JSON string, not an object -> malformed token.
    String token =
        b64url("{\"alg\":\"HS256\",\"typ\":\"JWT\"}")
            + "."
            + b64url("\"not-an-object\"")
            + "."
            + b64url(new byte[32]);
    assertThatThrownBy(() -> validator().validate(token))
        .isInstanceOf(SharedSecretJwtException.class)
        .extracting(throwable -> ((SharedSecretJwtException) throwable).getStatus())
        .isEqualTo(401);
  }
}
