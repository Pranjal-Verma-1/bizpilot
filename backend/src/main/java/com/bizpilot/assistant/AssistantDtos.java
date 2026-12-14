package com.bizpilot.assistant;

import com.bizpilot.inventory.InventoryDtos.ProductStatus;
import com.bizpilot.validation.NoControlChars;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class AssistantDtos {
  private AssistantDtos() {}

  public enum AssistantOperation {
    TODAY_SALES_AND_COLLECTIONS,
    REORDER_STOCK_REVIEW,
    OVERDUE_CUSTOMERS,
    OUTSTANDING_CUSTOMERS,
    TOP_SELLING_PRODUCTS,
    UNSUPPORTED
  }

  public enum AssistantLanguage {
    ENGLISH,
    HINGLISH
  }

  public record AskRequest(
      @Size(max = 400, message = "Question must be at most 400 characters.")
          @NoControlChars(
              allowNewlines = true,
              message = "Question contains invalid control characters.")
          String question,
      AssistantOperation operation,
      AssistantLanguage language) {}

  public record SupportedQuestionExample(
      AssistantOperation operation, String hinglishPrompt, String englishPrompt) {}

  public record TodaySalesData(
      LocalDate businessDate,
      BigDecimal salesTodayAmount,
      long salesTodayCount,
      BigDecimal paymentsReceivedToday) {}

  public record ReorderProductItem(
      UUID productId,
      String name,
      String sku,
      int stockOnHand,
      int lowStockThreshold,
      ProductStatus status,
      long unitsSoldLast7Days,
      UUID preferredSupplierId,
      String preferredSupplierName,
      String advisoryNote) {
    public ReorderProductItem(
        UUID productId,
        String name,
        String sku,
        int stockOnHand,
        int lowStockThreshold,
        ProductStatus status,
        long unitsSoldLast7Days,
        String advisoryNote) {
      this(
          productId,
          name,
          sku,
          stockOnHand,
          lowStockThreshold,
          status,
          unitsSoldLast7Days,
          null,
          null,
          advisoryNote);
    }
  }

  public record ReorderReviewData(
      LocalDate startDate,
      LocalDate endDate,
      boolean anySalesInPeriod,
      long totalProducts,
      long totalFlaggedProducts,
      int displayedCount,
      List<ReorderProductItem> products) {}

  public record OverdueCustomerReceipt(
      UUID saleId, String saleReference, BigDecimal balanceDue, LocalDate dueDate) {}

  public record OverdueCustomerGroup(
      UUID customerId,
      String customerName,
      String customerPhone,
      BigDecimal overdueTotal,
      long totalReceiptsForCustomer,
      int displayedReceiptsForCustomer,
      LocalDate oldestDueDate,
      List<OverdueCustomerReceipt> receipts) {}

  public record OverdueCustomersData(
      LocalDate businessDate,
      BigDecimal totalOverdueAmount,
      long totalOverdueCustomers,
      int displayedOverdueCustomers,
      long totalOverdueReceipts,
      int displayedOverdueReceipts,
      List<OverdueCustomerGroup> customers) {}

  public record OutstandingCustomerReceipt(
      UUID saleId,
      String saleReference,
      BigDecimal balanceDue,
      LocalDate dueDate,
      boolean overdue,
      boolean dueToday) {}

  public record OutstandingCustomerGroup(
      UUID customerId,
      String customerName,
      String customerPhone,
      BigDecimal totalOutstanding,
      BigDecimal overdueAmount,
      long totalReceiptsForCustomer,
      int displayedReceiptsForCustomer,
      LocalDate oldestDueDate,
      List<OutstandingCustomerReceipt> receipts) {}

  public record OutstandingCustomersData(
      LocalDate businessDate,
      BigDecimal totalOutstandingAmount,
      BigDecimal totalOverdueAmount,
      long totalOutstandingCustomers,
      int displayedOutstandingCustomers,
      long totalOutstandingReceipts,
      int displayedOutstandingReceipts,
      List<OutstandingCustomerGroup> customers) {}

  public record TopSellingProductItem(
      UUID productId,
      String name,
      String sku,
      long unitsSold,
      BigDecimal salesValue,
      int rank,
      boolean tied) {}

  public record TopSellingProductsData(
      LocalDate startDate,
      LocalDate endDate,
      long totalProductsSold,
      int displayedCount,
      boolean anyTies,
      List<TopSellingProductItem> products) {}

  public record AskResponse(
      String status,
      AssistantOperation operation,
      AssistantLanguage language,
      LocalDate businessDate,
      String headline,
      String explanation,
      boolean emptyResult,
      TodaySalesData todaySales,
      ReorderReviewData reorderReview,
      OverdueCustomersData overdueCustomers,
      OutstandingCustomersData outstandingCustomers,
      TopSellingProductsData topSellingProducts,
      List<SupportedQuestionExample> examples) {}
}
