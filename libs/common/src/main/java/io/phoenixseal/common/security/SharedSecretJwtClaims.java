package io.phoenixseal.common.security;

/**
 * Verified claims from a shared-secret JWT. {@code sub} holds the user id and {@code device} holds
 * the device id read from the {@code dev} claim.
 */
public record SharedSecretJwtClaims(String sub, String device) {}
