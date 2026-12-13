package io.phoenixseal.presence.model;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

/**
 * Tracks the last emitted presence state for a user. Used to detect transitions and avoid duplicate
 * events.
 */
@Table("user_presence_state")
public class UserPresenceState {

  @Id
  @Column("user_id")
  private UUID userId;

  @Column("presence")
  private String presence; // ONLINE or OFFLINE

  @Column("last_emitted_at")
  private Instant lastEmittedAt;

  @Column("last_derived_at")
  private Instant lastDerivedAt;

  @Column("consecutive_same_state_count")
  private int consecutiveSameStateCount;

  @Column("updated_at")
  private Instant updatedAt;

  /** Creates an empty presence state for persistence mapping. */
  public UserPresenceState() {}

  /**
   * Creates an initial presence state.
   *
   * @param userId the user this state belongs to
   * @param presence the derived presence value
   * @param now the derivation timestamp
   */
  public UserPresenceState(UUID userId, String presence, Instant now) {
    this.userId = userId;
    this.presence = presence;
    this.lastEmittedAt = now;
    this.lastDerivedAt = now;
    this.consecutiveSameStateCount = 1;
    this.updatedAt = now;
  }

  public UUID getUserId() {
    return userId;
  }

  public void setUserId(UUID userId) {
    this.userId = userId;
  }

  public String getPresence() {
    return presence;
  }

  public void setPresence(String presence) {
    this.presence = presence;
  }

  public Instant getLastEmittedAt() {
    return lastEmittedAt;
  }

  public void setLastEmittedAt(Instant lastEmittedAt) {
    this.lastEmittedAt = lastEmittedAt;
  }

  public Instant getLastDerivedAt() {
    return lastDerivedAt;
  }

  public void setLastDerivedAt(Instant lastDerivedAt) {
    this.lastDerivedAt = lastDerivedAt;
  }

  public int getConsecutiveSameStateCount() {
    return consecutiveSameStateCount;
  }

  public void setConsecutiveSameStateCount(int consecutiveSameStateCount) {
    this.consecutiveSameStateCount = consecutiveSameStateCount;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  public void setUpdatedAt(Instant updatedAt) {
    this.updatedAt = updatedAt;
  }

  /** Checks if the presence has transitioned to a new state. */
  public boolean isTransition(String newPresence) {
    return !this.presence.equals(newPresence);
  }
}
