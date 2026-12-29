package io.phoenixseal.user.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class UserModelTest {

  @Test
  void userConstructorPopulatesFields() {
    UUID userId = UUID.randomUUID();
    User user = new User(userId, "tariq", "Tariq");

    assertThat(user.getUserId()).isEqualTo(userId);
    assertThat(user.getUsername()).isEqualTo("tariq");
    assertThat(user.getDisplayName()).isEqualTo("Tariq");
    assertThat(user.getCreatedAt()).isNotNull();
    assertThat(user.getUpdatedAt()).isNotNull();
  }

  @Test
  void userSettersReplaceValues() {
    User user = new User();
    UUID userId = UUID.randomUUID();
    Instant timestamp = Instant.now();

    user.setUserId(userId);
    user.setUsername("someone");
    user.setDisplayName("Someone");
    user.setAbout("About");
    user.setAvatarUrl("https://example.test/avatar");
    user.setCreatedAt(timestamp);
    user.setUpdatedAt(timestamp);

    assertThat(user.getUserId()).isEqualTo(userId);
    assertThat(user.getUsername()).isEqualTo("someone");
    assertThat(user.getDisplayName()).isEqualTo("Someone");
    assertThat(user.getAbout()).isEqualTo("About");
    assertThat(user.getAvatarUrl()).isEqualTo("https://example.test/avatar");
    assertThat(user.getCreatedAt()).isEqualTo(timestamp);
    assertThat(user.getUpdatedAt()).isEqualTo(timestamp);
  }

  @Test
  void userExposesIdAndFreshFlag() {
    UUID userId = UUID.randomUUID();

    User fresh = new User(userId, "alice", "Alice");
    User mapped = new User();

    assertThat(fresh.getId()).isEqualTo(userId);
    assertThat(fresh.isNew()).isTrue();
    assertThat(mapped.isNew()).isFalse();
  }
}
