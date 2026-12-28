package io.phoenixseal.message.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link ConversationRef}. */
class ConversationRefTest {

  @Test
  void onCreateDefaultsCreatedAtWhenMissing() {
    ConversationRef ref = new ConversationRef();
    ref.setConversationId(UUID.randomUUID());

    ref.onCreate();

    assertThat(ref.getCreatedAt()).isNotNull();
  }

  @Test
  void onCreatePreservesExistingCreatedAt() {
    Instant createdAt = Instant.parse("2026-01-01T00:00:00Z");
    ConversationRef ref = new ConversationRef();
    ref.setCreatedAt(createdAt);

    ref.onCreate();

    assertThat(ref.getCreatedAt()).isEqualTo(createdAt);
  }
}
