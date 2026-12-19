package io.phoenixseal.user.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ContactSettingsModelTest {
  @Test
  void settingsStoresAndExposesFields() {
    UUID userId = UUID.randomUUID();
    ContactSettings settings = new ContactSettings(userId, true);
    Instant time = Instant.parse("2026-01-01T00:00:00Z");

    settings.setUpdatedAt(time);
    settings.setMutualApproval(false);

    assertThat(settings.getUserId()).isEqualTo(userId);
    assertThat(settings.isMutualApproval()).isFalse();
    assertThat(settings.getUpdatedAt()).isEqualTo(time);
  }
}
