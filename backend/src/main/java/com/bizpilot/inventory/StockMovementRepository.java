package com.bizpilot.inventory;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StockMovementRepository extends JpaRepository<StockMovementEntity, UUID> {

  List<StockMovementEntity> findAllByWorkspaceIdAndProductIdOrderByCreatedAtDesc(
      UUID workspaceId, UUID productId);

  List<StockMovementEntity> findTop10ByWorkspaceIdAndMovementTypeOrderByCreatedAtDescIdDesc(
      UUID workspaceId, String movementType);
}
