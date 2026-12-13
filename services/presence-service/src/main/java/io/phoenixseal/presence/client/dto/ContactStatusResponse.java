package io.phoenixseal.presence.client.dto;

/**
 * Contact status envelope returned by the user-service internal endpoint.
 *
 * @param status the contact relationship status
 */
public record ContactStatusResponse(String status) {}
