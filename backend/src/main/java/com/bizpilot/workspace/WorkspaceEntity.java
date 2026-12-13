package com.bizpilot.workspace;

import com.bizpilot.user.UserEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "workspaces")
public class WorkspaceEntity {

  @Id
  private UUID id;

  @OneToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "owner_id", nullable = false, unique = true)
  private UserEntity owner;

  @Column(name = "owner_id", nullable = false, insertable = false, updatable = false)
  private UUID ownerId;

  @Column(name = "business_name", nullable = false, length = 140)
  private String businessName;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  protected WorkspaceEntity() {}

  public WorkspaceEntity(UUID id, UserEntity owner, String businessName) {
    this.id = id;
    this.owner = owner;
    this.businessName = businessName;
  }

  @PrePersist
  void onCreate() {
    if (id == null) {
      id = UUID.randomUUID();
    }
    if (createdAt == null) {
      createdAt = Instant.now();
    }
  }

  public UUID getId() {
    return id;
  }

  public UserEntity getOwner() {
    return owner;
  }

  public UUID getOwnerId() {
    return ownerId != null ? ownerId : (owner != null ? owner.getId() : null);
  }

  public String getBusinessName() {
    return businessName;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
