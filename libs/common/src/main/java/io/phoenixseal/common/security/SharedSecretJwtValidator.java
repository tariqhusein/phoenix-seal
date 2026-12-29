package io.phoenixseal.common.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Date;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Validates HS256 JWTs signed with the configured shared secret. Claims {@code sub}, {@code dev},
 * {@code exp}, {@code iss=phoenixseal-dev} are required (ADR-0002 &#167;1, AD-8). Fails closed when
 * the secret is not configured.
 */
@Component
public class SharedSecretJwtValidator {

  private static final String ISSUER = "phoenixseal-dev";
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final Mac mac;
  private final boolean configured;

  /**
   * Builds the HMAC verifier from the configured secret, or a fail-closed instance when the secret
   * is absent.
   */
  public SharedSecretJwtValidator(@Value("${phoenixseal.dev.jwt.secret:}") String secret) {
    boolean ok = secret != null && !secret.isBlank();
    this.configured = ok;
    if (ok) {
      try {
        this.mac = Mac.getInstance("HmacSHA256");
        this.mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      } catch (Exception e) {
        throw new IllegalStateException("Cannot initialize shared-secret JWT validator", e);
      }
    } else {
      this.mac = null;
    }
  }

  /** Returns whether a shared secret was configured at startup. */
  public boolean isConfigured() {
    return configured;
  }

  /** Verifies the token's signature, issuer, expiry, and identity claims. */
  public SharedSecretJwtClaims validate(String token) throws SharedSecretJwtException {
    if (!configured) {
      throw new SharedSecretJwtException(401, "shared secret is not configured");
    }
    if (token == null || token.isBlank()) {
      throw new SharedSecretJwtException(401, "missing token");
    }
    String[] parts = token.split("\\.");
    if (parts.length != 3) {
      throw new SharedSecretJwtException(401, "malformed token");
    }
    try {
      byte[] signingInput = (parts[0] + "." + parts[1]).getBytes(StandardCharsets.UTF_8);
      byte[] signature = base64UrlDecode(parts[2]);
      if (!MessageDigest.isEqual(mac.doFinal(signingInput), signature)) {
        throw new SharedSecretJwtException(401, "invalid signature");
      }
      @SuppressWarnings("unchecked")
      Map<String, Object> claims = MAPPER.readValue(base64UrlDecode(parts[1]), Map.class);
      if (!ISSUER.equals(String.valueOf(claims.getOrDefault("iss", "")))) {
        throw new SharedSecretJwtException(401, "wrong issuer");
      }
      Object exp = claims.get("exp");
      if (exp == null || new Date().getTime() >= ((Number) exp).longValue() * 1000L) {
        throw new SharedSecretJwtException(401, "token expired");
      }
      String sub = String.valueOf(claims.getOrDefault("sub", ""));
      String device = String.valueOf(claims.getOrDefault("dev", ""));
      if (sub.isBlank() || device.isBlank()) {
        throw new SharedSecretJwtException(401, "missing claims");
      }
      return new SharedSecretJwtClaims(sub, device);
    } catch (SharedSecretJwtException e) {
      throw e;
    } catch (Exception e) {
      throw new SharedSecretJwtException(401, "malformed token");
    }
  }

  private static byte[] base64UrlDecode(String s) {
    StringBuilder padded = new StringBuilder(s);
    while (padded.length() % 4 != 0) {
      padded.append('=');
    }
    return Base64.getUrlDecoder().decode(padded.toString());
  }
}
