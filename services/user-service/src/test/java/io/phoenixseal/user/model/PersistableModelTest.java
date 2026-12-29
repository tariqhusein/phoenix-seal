package io.phoenixseal.user.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Fresh-flag behaviour for assigned-id entities implementing {@code Persistable}. */
class PersistableModelTest {

  @Test
  void contactSettingsExposesIdAndFreshFlag() {
    UUID userId = UUID.randomUUID();

    ContactSettings fresh = new ContactSettings(userId, true);
    ContactSettings mapped = new ContactSettings();

    assertThat(fresh.getId()).isEqualTo(userId);
    assertThat(fresh.getUserId()).isEqualTo(userId);
    assertThat(fresh.isNew()).isTrue();
    assertThat(mapped.isNew()).isFalse();
  }

  @Test
  void deviceExposesIdAndFreshFlag() {
    UUID deviceId = UUID.randomUUID();
    UUID userId = UUID.randomUUID();

    Device fresh = new Device(deviceId, userId, "phone", "ANDROID");
    Device mapped = new Device();

    assertThat(fresh.getDeviceId()).isEqualTo(deviceId);
    assertThat(fresh.getId()).isEqualTo(deviceId);
    assertThat(fresh.isNew()).isTrue();
    assertThat(mapped.isNew()).isFalse();
  }
}
