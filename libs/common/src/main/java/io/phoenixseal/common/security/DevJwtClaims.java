package io.phoenixseal.common.security;

/**
 * Verified claims from a dev JWT. {@code sub} holds the user id and {@code device} holds the
 * device id read from the {@code dev} claim.
 */
public record DevJwtClaims(String sub, String device) {}
