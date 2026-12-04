package io.phoenixseal.common.security;

/**
 * Verified claims from a dev JWT: {@code sub} (user id) and {@code dev} (device id).
 */
public record DevJwtClaims(String sub, String dev) {
}
