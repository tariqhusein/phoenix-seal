package io.phoenixseal.user.model;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Transient;
import org.springframework.data.domain.Persistable;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

/**
 * User entity.
 *
 * <p>The primary key is the Keycloak subject, assigned rather than generated, so the entity
 * implements {@link Persistable} to tell Spring Data R2dbc inserts apart from updates. Without it,
 * {@code save()} on a new user issues an UPDATE that matches zero rows and persists nothing.
 */
@Table("users")
public class User implements Persistable<UUID> {

  @Id
  @Column("user_id")
  private UUID userId;

  @Column("username")
  private String username;

  @Column("display_name")
  private String displayName;

  @Column("about")
  private String about;

  @Column("avatar_url")
  private String avatarUrl;

  @Column("created_at")
  private Instant createdAt;

  @Column("updated_at")
  private Instant updatedAt;

  /** Marks entities created in application code (row mapping leaves this false). */
  @Transient private boolean fresh;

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
    this.fresh = true;
  }

  @Override
  public UUID getId() {
    return userId;
  }

  @Override
  public boolean isNew() {
    return fresh;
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

  public String getAbout() {
    return about;
  }

  public void setAbout(String about) {
    this.about = about;
  }

  public String getAvatarUrl() {
    return avatarUrl;
  }

  public void setAvatarUrl(String avatarUrl) {
    this.avatarUrl = avatarUrl;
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
