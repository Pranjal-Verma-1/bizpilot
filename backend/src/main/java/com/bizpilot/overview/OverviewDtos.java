package com.bizpilot.overview;

import com.bizpilot.inventory.InventoryDtos.ProductStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class OverviewDtos {
  private OverviewDtos() {}

  public enum ActivityEventType {
    SALE_RECORDED,
    LATER_PAYMENT,
    STOCK_ADJUSTMENT
  }

  public record RecentActivityItem(
      ActivityEventType eventType,
      UUID eventId,
      Instant occurredAt,
      UUID saleId,
      String saleReference,
      BigDecimal saleTotal,
      BigDecimal amountReceivedAtCheckout,
      UUID paymentId,
      BigDecimal paymentAmount,
      UUID customerId,
      String customerName,
      UUID productId,
      String productName,
      String productSku,
      Integer quantityDelta,
      Integer balanceBefore,
      Integer balanceAfter,
      String adjustmentReason) {}

  public record LowStockProductItem(
      UUID productId,
      String name,
      String sku,
      int stockOnHand,
      int lowStockThreshold,
      ProductStatus status) {}

  public record OverdueReceiptItem(
      UUID saleId,
      String saleReference,
      UUID customerId,
      String customerName,
      BigDecimal balanceDue,
      LocalDate dueDate) {}

  public record WorkspaceOverviewResponse(
      LocalDate businessDate,
      BigDecimal salesTodayAmount,
      long salesTodayCount,
      BigDecimal paymentsReceivedToday,
      BigDecimal outstandingNow,
      BigDecimal overdueNow,
      long totalProducts,
      long totalNeedsAttentionProducts,
      List<LowStockProductItem> needsAttentionProducts,
      long totalOverdueReceipts,
      List<OverdueReceiptItem> overdueReceipts,
      List<RecentActivityItem> recentActivity) {}
}
