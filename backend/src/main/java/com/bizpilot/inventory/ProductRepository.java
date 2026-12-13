package com.bizpilot.inventory;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductRepository extends JpaRepository<ProductEntity, UUID> {

  List<ProductEntity> findAllByWorkspaceIdOrderByNameAscCreatedAtAsc(UUID workspaceId);

  List<ProductEntity> findAllByWorkspaceIdAndPreferredSupplierIdOrderByNameAscCreatedAtAsc(
      UUID workspaceId, UUID preferredSupplierId);

  @Query(
      "SELECT p FROM ProductEntity p "
          + "WHERE p.workspaceId = :workspaceId AND p.stockOnHand <= p.lowStockThreshold "
          + "ORDER BY CASE WHEN p.stockOnHand = 0 THEN 0 ELSE 1 END ASC, p.stockOnHand ASC, LOWER(p.name) ASC, p.createdAt ASC")
  List<ProductEntity> findTopNeedsAttentionByWorkspaceId(
      @Param("workspaceId") UUID workspaceId, Pageable pageable);

  Optional<ProductEntity> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT p FROM ProductEntity p WHERE p.id = :id AND p.workspaceId = :workspaceId")
  Optional<ProductEntity> findByIdAndWorkspaceIdForUpdate(
      @Param("id") UUID id, @Param("workspaceId") UUID workspaceId);

  interface ProductCountSummary {
    long getTotalProducts();

    long getNeedsAttentionProducts();
  }

  long countByWorkspaceId(UUID workspaceId);

  @Query(
      "SELECT COUNT(p) AS totalProducts, "
          + "COALESCE(SUM(CASE WHEN p.stockOnHand <= p.lowStockThreshold THEN 1L ELSE 0L END), 0L) AS needsAttentionProducts "
          + "FROM ProductEntity p WHERE p.workspaceId = :workspaceId")
  ProductCountSummary summarizeCountsByWorkspaceId(@Param("workspaceId") UUID workspaceId);

  @Query(
      "SELECT CASE WHEN COUNT(p) > 0 THEN true ELSE false END FROM ProductEntity p "
          + "WHERE p.workspaceId = :workspaceId AND LOWER(TRIM(p.sku)) = :normalizedSku")
  boolean existsByWorkspaceIdAndNormalizedSku(
      @Param("workspaceId") UUID workspaceId, @Param("normalizedSku") String normalizedSku);

  @Query(
      "SELECT CASE WHEN COUNT(p) > 0 THEN true ELSE false END FROM ProductEntity p "
          + "WHERE p.workspaceId = :workspaceId AND LOWER(TRIM(p.sku)) = :normalizedSku AND p.id <> :excludeId")
  boolean existsByWorkspaceIdAndNormalizedSkuExcludingId(
      @Param("workspaceId") UUID workspaceId,
      @Param("normalizedSku") String normalizedSku,
      @Param("excludeId") UUID excludeId);
}
