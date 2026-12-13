package io.phoenixseal.user.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DeviceModelTest {

  @Test
  void deviceConstructorPopulatesFields() {
    UUID deviceId = UUID.randomUUID();
    UUID userId = UUID.randomUUID();
    Device device = new Device(deviceId, userId, "Pixel", "android");

    assertThat(device.getDeviceId()).isEqualTo(deviceId);
    assertThat(device.getUserId()).isEqualTo(userId);
    assertThat(device.getDeviceName()).isEqualTo("Pixel");
    assertThat(device.getPlatform()).isEqualTo("android");
    assertThat(device.getCreatedAt()).isNotNull();
    assertThat(device.getUpdatedAt()).isNotNull();
  }

  @Test
  void deviceSettersReplaceValues() {
    Device device = new Device();
    UUID deviceId = UUID.randomUUID();
    UUID userId = UUID.randomUUID();
    Instant timestamp = Instant.now();
    byte[] publicKey = new byte[] {1, 2, 3};

    device.setDeviceId(deviceId);
    device.setUserId(userId);
    device.setDeviceName("iPhone");
    device.setPlatform("ios");
    device.setPushToken("push-token");
    device.setPublicKey(publicKey);
    device.setCreatedAt(timestamp);
    device.setUpdatedAt(timestamp);
    device.setLastSeenAt(timestamp);

    assertThat(device.getDeviceId()).isEqualTo(deviceId);
    assertThat(device.getUserId()).isEqualTo(userId);
    assertThat(device.getDeviceName()).isEqualTo("iPhone");
    assertThat(device.getPlatform()).isEqualTo("ios");
    assertThat(device.getPushToken()).isEqualTo("push-token");
    assertThat(device.getPublicKey()).isEqualTo(publicKey);
    assertThat(device.getCreatedAt()).isEqualTo(timestamp);
    assertThat(device.getUpdatedAt()).isEqualTo(timestamp);
    assertThat(device.getLastSeenAt()).isEqualTo(timestamp);
  }
}
