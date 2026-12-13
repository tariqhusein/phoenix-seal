package io.phoenixseal.presence.web;

import java.util.List;

/** Paginated response for contacts presence list. */
public record ContactsPresenceResponse(
    List<PresenceResponse> presence,
    int page,
    int size,
    long totalElements,
    int totalPages,
    boolean hasNext) {}
