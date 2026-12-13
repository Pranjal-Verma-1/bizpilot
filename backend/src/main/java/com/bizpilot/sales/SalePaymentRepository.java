package com.bizpilot.sales;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SalePaymentRepository extends JpaRepository<SalePaymentEntity, UUID> {

  Optional<SalePaymentEntity> findByWorkspaceIdAndRequestId(UUID workspaceId, String requestId);

  List<SalePaymentEntity> findAllByWorkspaceIdAndSaleIdOrderByPaidAtAscIdAsc(
      UUID workspaceId, UUID saleId);

  List<SalePaymentEntity> findTop10ByWorkspaceIdAndPaymentTypeOrderByPaidAtDescIdDesc(
      UUID workspaceId, String paymentType);

  @Query(
      "SELECT COALESCE(SUM(p.amount), 0) FROM SalePaymentEntity p "
          + "WHERE p.workspaceId = :workspaceId "
          + "AND p.paymentType IN ('AT_SALE', 'LATER_PAYMENT') "
          + "AND p.paidAt >= :dayStart AND p.paidAt < :dayEnd")
  BigDecimal sumPaymentsReceivedForDay(
      @Param("workspaceId") UUID workspaceId,
      @Param("dayStart") Instant dayStart,
      @Param("dayEnd") Instant dayEnd);
}
