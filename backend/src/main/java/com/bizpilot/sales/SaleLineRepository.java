package com.bizpilot.sales;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SaleLineRepository extends JpaRepository<SaleLineEntity, UUID> {

  interface ProductUnitsSoldAggregate {
    UUID getProductId();

    long getUnitsSold();
  }

  interface ProductSalesAggregate {
    UUID getProductId();

    long getUnitsSold();

    java.math.BigDecimal getSalesValue();
  }

  List<SaleLineEntity> findAllByWorkspaceIdAndSaleIdOrderByLineOrderAsc(
      UUID workspaceId, UUID saleId);

  List<SaleLineEntity> findAllByWorkspaceIdAndSaleIdIn(UUID workspaceId, List<UUID> saleIds);

  @Query(
      "SELECT sl.productId AS productId, COALESCE(SUM(sl.quantity), 0) AS unitsSold "
          + "FROM SaleLineEntity sl JOIN SaleEntity s ON sl.saleId = s.id "
          + "WHERE sl.workspaceId = :workspaceId "
          + "AND s.workspaceId = :workspaceId "
          + "AND s.createdAt >= :windowStart AND s.createdAt < :windowEnd "
          + "GROUP BY sl.productId")
  List<ProductUnitsSoldAggregate> sumUnitsSoldByProductInWindow(
      @Param("workspaceId") UUID workspaceId,
      @Param("windowStart") Instant windowStart,
      @Param("windowEnd") Instant windowEnd);

  @Query(
      "SELECT sl.productId AS productId, "
          + "COALESCE(SUM(sl.quantity), 0) AS unitsSold, "
          + "COALESCE(SUM(sl.lineTotal), 0) AS salesValue "
          + "FROM SaleLineEntity sl JOIN SaleEntity s ON sl.saleId = s.id "
          + "WHERE sl.workspaceId = :workspaceId "
          + "AND s.workspaceId = :workspaceId "
          + "AND s.createdAt >= :windowStart AND s.createdAt < :windowEnd "
          + "GROUP BY sl.productId")
  List<ProductSalesAggregate> sumSalesByProductInWindow(
      @Param("workspaceId") UUID workspaceId,
      @Param("windowStart") Instant windowStart,
      @Param("windowEnd") Instant windowEnd);
}
