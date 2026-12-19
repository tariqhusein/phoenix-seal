package io.phoenixseal.user.model;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

/** Per-user contact approval settings. */
@Table("contact_settings")
public class ContactSettings {
  @Id @Column("user_id") private UUID userId;
  @Column("mutual_approval") private boolean mutualApproval;
  @Column("updated_at") private Instant updatedAt;

  public ContactSettings() {}
  public ContactSettings(UUID userId, boolean mutualApproval) {
    this.userId = userId;
    this.mutualApproval = mutualApproval;
    this.updatedAt = Instant.now();
  }
  public UUID getUserId() { return userId; }
  public void setUserId(UUID userId) { this.userId = userId; }
  public boolean isMutualApproval() { return mutualApproval; }
  public void setMutualApproval(boolean mutualApproval) { this.mutualApproval = mutualApproval; }
  public Instant getUpdatedAt() { return updatedAt; }
  public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
