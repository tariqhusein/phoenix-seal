package io.phoenixseal.user.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BlockModelTest {
  @Test
  void blockStoresAndExposesFields() {
    UUID owner = UUID.randomUUID();
    UUID blocked = UUID.randomUUID();
    Block block = new Block(owner, blocked);
    Instant time = Instant.parse("2026-01-01T00:00:00Z");

    block.setId(7L);
    block.setBlockedAt(time);

    assertThat(block.getId()).isEqualTo(7L);
    assertThat(block.getUserId()).isEqualTo(owner);
    assertThat(block.getBlockedUserId()).isEqualTo(blocked);
    assertThat(block.getBlockedAt()).isEqualTo(time);
  }
}
