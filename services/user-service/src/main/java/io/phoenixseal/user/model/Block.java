package io.phoenixseal.user.model;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

/** A one-way block owned by a user. */
@Table("blocks")
public class Block {
  @Id private Long id;
  @Column("user_id") private UUID userId;
  @Column("blocked_user_id") private UUID blockedUserId;
  @Column("blocked_at") private Instant blockedAt;

  public Block() {}

  public Block(UUID userId, UUID blockedUserId) {
    this.userId = userId;
    this.blockedUserId = blockedUserId;
    this.blockedAt = Instant.now();
  }

  public Long getId() { return id; }
  public void setId(Long id) { this.id = id; }
  public UUID getUserId() { return userId; }
  public void setUserId(UUID userId) { this.userId = userId; }
  public UUID getBlockedUserId() { return blockedUserId; }
  public void setBlockedUserId(UUID blockedUserId) { this.blockedUserId = blockedUserId; }
  public Instant getBlockedAt() { return blockedAt; }
  public void setBlockedAt(Instant blockedAt) { this.blockedAt = blockedAt; }
}
