package io.phoenixseal.user.repository;

import io.phoenixseal.user.model.ContactSettings;
import java.util.UUID;
import org.springframework.data.r2dbc.repository.R2dbcRepository;

/** Repository for contact settings. */
public interface ContactSettingsRepository extends R2dbcRepository<ContactSettings, UUID> {}
