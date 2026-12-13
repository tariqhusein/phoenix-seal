package io.phoenixseal.user.model;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

/** User entity. */
@Table("users")
public class User {

  @Id
  @Column("user_id")
  private UUID userId;

  @Column("username")
  private String username;

  @Column("display_name")
  private String displayName;

  @Column("created_at")
  private Instant createdAt;

  @Column("updated_at")
  private Instant updatedAt;

  /** Creates an empty user for persistence mapping. */
  public User() {}

  /**
   * Creates a user.
   *
   * @param userId the user identifier
   * @param username the login name
   * @param displayName the displayed name
   */
  public User(UUID userId, String username, String displayName) {
    this.userId = userId;
    this.username = username;
    this.displayName = displayName;
    this.createdAt = Instant.now();
    this.updatedAt = Instant.now();
  }

  public UUID getUserId() {
    return userId;
  }

  public void setUserId(UUID userId) {
    this.userId = userId;
  }

  public String getUsername() {
    return username;
  }

  public void setUsername(String username) {
    this.username = username;
  }

  public String getDisplayName() {
    return displayName;
  }

  public void setDisplayName(String displayName) {
    this.displayName = displayName;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(Instant createdAt) {
    this.createdAt = createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  public void setUpdatedAt(Instant updatedAt) {
    this.updatedAt = updatedAt;
  }
}
