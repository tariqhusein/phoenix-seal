package io.phoenixseal.presence.client.dto;

import java.util.List;
import java.util.UUID;

/** Response for internal contacts list endpoint. */
public record ContactsListResponse(List<UUID> contactUserIds) {}
