package com.bizpilot.workspace;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WorkspaceRepository extends JpaRepository<WorkspaceEntity, UUID> {

  Optional<WorkspaceEntity> findByOwnerId(UUID ownerId);

  @Query("SELECT w FROM WorkspaceEntity w JOIN FETCH w.owner WHERE w.owner.id = :ownerId")
  Optional<WorkspaceEntity> findByOwnerIdWithOwner(@Param("ownerId") UUID ownerId);

  @Query("SELECT w FROM WorkspaceEntity w JOIN FETCH w.owner WHERE w.id = :id")
  Optional<WorkspaceEntity> findByIdWithOwner(@Param("id") UUID id);

  boolean existsByOwnerId(UUID ownerId);
}
