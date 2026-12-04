package io.phoenixseal.common.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Date;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Validates HS256 dev JWTs signed with {@code PHOENIXSEAL_DEV_JWT_SECRET}.
 * Claims {@code sub}, {@code dev}, {@code exp}, {@code iss=phoenixseal-dev} are required
 * (ADR-0002 &#167;1, AD-8). Fails closed when the secret is not configured.
 */
@Component
public class DevJwtValidator {

    private static final String ISSUER = "phoenixseal-dev";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final Mac mac;
    private final boolean configured;

    public DevJwtValidator(@Value("${phoenixseal.dev.jwt.secret:}") String secret) {
        boolean ok = secret != null && !secret.isBlank();
        this.configured = ok;
        if (ok) {
            try {
                this.mac = Mac.getInstance("HmacSHA256");
                this.mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            } catch (Exception e) {
                throw new IllegalStateException("Cannot initialize dev JWT validator", e);
            }
        } else {
            this.mac = null;
        }
    }

    public DevJwtClaims validate(String token) throws DevJwtException {
        if (!configured) {
            throw new DevJwtException(401, "dev JWT secret is not configured");
        }
        if (token == null || token.isBlank()) {
            throw new DevJwtException(401, "missing token");
        }
        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            throw new DevJwtException(401, "malformed token");
        }
        try {
            byte[] signingInput = (parts[0] + "." + parts[1]).getBytes(StandardCharsets.UTF_8);
            byte[] signature = base64UrlDecode(parts[2]);
            if (!MessageDigest.isEqual(mac.doFinal(signingInput), signature)) {
                throw new DevJwtException(401, "invalid signature");
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> claims = MAPPER.readValue(base64UrlDecode(parts[1]), Map.class);
            if (!ISSUER.equals(String.valueOf(claims.getOrDefault("iss", "")))) {
                throw new DevJwtException(401, "wrong issuer");
            }
            Object exp = claims.get("exp");
            if (exp == null || new Date().getTime() >= ((Number) exp).longValue() * 1000L) {
                throw new DevJwtException(401, "token expired");
            }
            String sub = String.valueOf(claims.getOrDefault("sub", ""));
            String dev = String.valueOf(claims.getOrDefault("dev", ""));
            if (sub.isBlank() || dev.isBlank()) {
                throw new DevJwtException(401, "missing claims");
            }
            return new DevJwtClaims(sub, dev);
        } catch (DevJwtException e) {
            throw e;
        } catch (Exception e) {
            throw new DevJwtException(401, "malformed token");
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
