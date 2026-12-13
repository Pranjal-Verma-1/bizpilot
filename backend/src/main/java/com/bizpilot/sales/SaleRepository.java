package com.bizpilot.sales;

import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SaleRepository extends JpaRepository<SaleEntity, UUID> {

  interface DailySaleTotals {
    BigDecimal getTotalAmount();

    long getSaleCount();
  }

  Optional<SaleEntity> findByWorkspaceIdAndRequestId(UUID workspaceId, String requestId);

  Optional<SaleEntity> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT s FROM SaleEntity s WHERE s.id = :id AND s.workspaceId = :workspaceId")
  Optional<SaleEntity> findByIdAndWorkspaceIdForUpdate(
      @Param("id") UUID id, @Param("workspaceId") UUID workspaceId);

  List<SaleEntity> findTop25ByWorkspaceIdOrderByCreatedAtDesc(UUID workspaceId);

  List<SaleEntity> findTop10ByWorkspaceIdOrderByCreatedAtDescIdDesc(UUID workspaceId);

  List<SaleEntity> findAllByWorkspaceIdAndBalanceDueGreaterThan(UUID workspaceId, BigDecimal zero);

  List<SaleEntity> findAllByWorkspaceIdAndCustomerIdIsNotNullAndBalanceDueGreaterThan(
      UUID workspaceId, BigDecimal zero);

  List<SaleEntity> findAllByWorkspaceIdAndCustomerIdOrderByCreatedAtDesc(
      UUID workspaceId, UUID customerId);

  @Query(
      "SELECT COALESCE(SUM(s.totalAmount), 0) AS totalAmount, COUNT(s) AS saleCount "
          + "FROM SaleEntity s "
          + "WHERE s.workspaceId = :workspaceId AND s.createdAt >= :dayStart AND s.createdAt < :dayEnd")
  DailySaleTotals sumSalesForDay(
      @Param("workspaceId") UUID workspaceId,
      @Param("dayStart") Instant dayStart,
      @Param("dayEnd") Instant dayEnd);
}
