package io.phoenixseal.user.model;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Transient;
import org.springframework.data.domain.Persistable;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

/**
 * Per-user contact approval settings.
 *
 * <p>The primary key is the assigned user id, so the entity implements {@link Persistable} to
 * distinguish inserts from updates; otherwise saving initial settings would update zero rows.
 */
@Table("contact_settings")
public class ContactSettings implements Persistable<UUID> {
  @Id @Column("user_id") private UUID userId;
  @Column("mutual_approval") private boolean mutualApproval;
  @Column("updated_at") private Instant updatedAt;

  /** Marks entities created in application code (row mapping leaves this false). */
  @Transient private boolean fresh;

  public ContactSettings() {}
  public ContactSettings(UUID userId, boolean mutualApproval) {
    this.userId = userId;
    this.mutualApproval = mutualApproval;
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
  public UUID getUserId() { return userId; }
  public void setUserId(UUID userId) { this.userId = userId; }
  public boolean isMutualApproval() { return mutualApproval; }
  public void setMutualApproval(boolean mutualApproval) { this.mutualApproval = mutualApproval; }
  public Instant getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
