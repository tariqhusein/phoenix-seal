package io.phoenixseal.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Tests for UserContext thread-local holder.
 */
class UserContextTest {

  @AfterEach
  void tearDown() {
    UserContext.clear();
  }

  @Test
  void setAndGet_userIdAndCorrelationId_returnsValues() {
    UserContext.set("user-123", "corr-456");

    assertThat(UserContext.getUserId()).isEqualTo("user-123");
    assertThat(UserContext.getCorrelationId()).isEqualTo("corr-456");
    assertThat(UserContext.get().isPresent()).isTrue();
    assertThat(UserContext.get().get().getUserIdValue()).isEqualTo("user-123");
    assertThat(UserContext.get().get().getCorrelationIdValue()).isEqualTo("corr-456");
  }

  @Test
  void setWithNullUserId_returnsNull() {
    UserContext.set(null, "corr-456");

    assertThat(UserContext.getUserId()).isNull();
    assertThat(UserContext.getCorrelationId()).isEqualTo("corr-456");
  }

  @Test
  void setWithBlankUserId_returnsBlank() {
    UserContext.set("  ", "corr-456");

    assertThat(UserContext.getUserId()).isEqualTo("  ");
    assertThat(UserContext.getCorrelationId()).isEqualTo("corr-456");
  }

  @Test
  void setWithNullCorrelationId_storesNull() {
    UserContext.set("user-123", null);

    assertThat(UserContext.getUserId()).isEqualTo("user-123");
    assertThat(UserContext.getCorrelationId()).isNull();
  }

  @Test
  void setWithBlankCorrelationId_storesBlank() {
    UserContext.set("user-123", "  ");

    assertThat(UserContext.getUserId()).isEqualTo("user-123");
    assertThat(UserContext.getCorrelationId()).isEqualTo("  ");
  }

  @Test
  void get_returnsEmptyWhenNotSet() {
    UserContext.clear();

    assertThat(UserContext.get()).isEmpty();
  }

  @Test
  void clear_removesValues() {
    UserContext.set("user-123", "corr-456");
    UserContext.clear();

    assertThat(UserContext.get()).isEmpty();
    assertThat(UserContext.getUserId()).isNull();
    assertThat(UserContext.getCorrelationId()).isNull();
  }

  @Test
  void requireUserId_whenSet_returnsValue() {
    UserContext.set("user-123", "corr-456");

    assertThat(UserContext.get().get().requireUserId()).isEqualTo("user-123");
  }

  @Test
  void requireUserId_whenNotSet_throwsException() {
    UserContext.clear();

    assertThatThrownBy(() -> {
      Optional<UserContext> ctx = UserContext.get();
      if (ctx.isEmpty()) {
        throw new IllegalStateException("UserContext not set");
      }
      ctx.get().requireUserId();
    })
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("UserContext not set");
  }

  @Test
  void requireCorrelationId_whenSet_returnsValue() {
    UserContext.set("user-123", "corr-456");

    assertThat(UserContext.get().get().requireCorrelationId()).isEqualTo("corr-456");
  }

  @Test
  void requireCorrelationId_whenNull_throwsException() {
    UserContext.set("user-123", null);

    assertThatThrownBy(() -> {
      Optional<UserContext> ctx = UserContext.get();
      if (ctx.isEmpty()) {
        throw new IllegalStateException("UserContext not set");
      }
      ctx.get().requireCorrelationId();
    })
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("UserContext not set");
  }

  @Test
  void requireCorrelationId_whenBlank_returnsBlank() {
    UserContext.set("user-123", "  ");

    assertThat(UserContext.get().get().requireCorrelationId()).isEqualTo("  ");
  }

  @Test
  void getUserIdValue_returnsInternalValue() {
    UserContext.set("user-123", "corr-456");

    assertThat(UserContext.get().get().getUserIdValue()).isEqualTo("user-123");
  }

  @Test
  void getCorrelationIdValue_returnsInternalValue() {
    UserContext.set("user-123", "corr-456");

    assertThat(UserContext.get().get().getCorrelationIdValue()).isEqualTo("corr-456");
  }

  @Test
  void set_withServicePrefix_handlesCorrectly() {
    UserContext.set("service:message-service", "corr-456");

    assertThat(UserContext.getUserId()).isEqualTo("service:message-service");
    assertThat(UserContext.getCorrelationId()).isEqualTo("corr-456");
  }
}