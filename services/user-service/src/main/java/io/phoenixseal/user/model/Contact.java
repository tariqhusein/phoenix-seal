package io.phoenixseal.user.model;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

/** Contact relationship entity. */
@Table("contacts")
public class Contact {

  @Id private Long id;

  @Column("user_id")
  private UUID userId;

  @Column("contact_user_id")
  private UUID contactUserId;

  @Column("status")
  private String status; // PENDING, ACCEPTED, BLOCKED

  @Column("created_at")
  private Instant createdAt;

  @Column("updated_at")
  private Instant updatedAt;

  /** Creates an empty contact for persistence mapping. */
  public Contact() {}

  /**
   * Creates a contact relationship.
   *
   * @param userId the owning user
   * @param contactUserId the related user
   * @param status relationship status (PENDING, ACCEPTED, BLOCKED)
   */
  public Contact(UUID userId, UUID contactUserId, String status) {
    this.userId = userId;
    this.contactUserId = contactUserId;
    this.status = status;
    this.createdAt = Instant.now();
    this.updatedAt = Instant.now();
  }

  public Long getId() {
    return id;
  }

  public void setId(Long id) {
    this.id = id;
  }

  public UUID getUserId() {
    return userId;
  }

  public void setUserId(UUID userId) {
    this.userId = userId;
  }

  public UUID getContactUserId() {
    return contactUserId;
  }

  public void setContactUserId(UUID contactUserId) {
    this.contactUserId = contactUserId;
  }

  public String getStatus() {
    return status;
  }

  public void setStatus(String status) {
    this.status = status;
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
