package io.phoenixseal.presence.client.dto;

import java.util.UUID;

/** Device information returned by user-service internal endpoint. */
public record DeviceInfo(UUID deviceId, UUID userId) {}
