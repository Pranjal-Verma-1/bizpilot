package com.bizpilot.sales;

import com.bizpilot.validation.NoControlChars;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class SaleDtos {
  private SaleDtos() {}

  public record ConfirmSaleLineRequest(
      @NotNull(message = "Product is required.") UUID productId,
      @NotNull(message = "Quantity is required.")
          @Min(value = 1, message = "Quantity must be at least 1.")
          @Max(value = 1_000_000, message = "Quantity must be at most 1,000,000.")
          Integer quantity,
      @DecimalMin(value = "0.00", message = "Unit price cannot be negative.")
          @Digits(
              integer = 10,
              fraction = 2,
              message = "Unit price can have at most 2 decimals.")
          BigDecimal expectedUnitPrice) {}

  public record ConfirmSaleRequest(
      @NotBlank(message = "Request ID is required.")
          @Size(max = 120, message = "Request ID must be at most 120 characters.")
          @NoControlChars(message = "Request ID contains invalid characters.")
          String requestId,
      @NotEmpty(message = "Add at least one item to the cart before confirming.")
          @Size(max = 100, message = "A single sale can have at most 100 line items.")
          @Valid
          List<ConfirmSaleLineRequest> items,
      UUID customerId,
      @DecimalMin(value = "0.00", message = "Amount received cannot be negative.")
          @Digits(
              integer = 10,
              fraction = 2,
              message = "Amount received can have at most 2 decimals.")
          BigDecimal amountReceived,
      LocalDate dueDate) {
    public ConfirmSaleRequest(String requestId, List<ConfirmSaleLineRequest> items) {
      this(requestId, items, null, null, null);
    }
  }

  public record RecordPaymentRequest(
      @NotBlank(message = "Request ID is required.")
          @Size(max = 120, message = "Request ID must be at most 120 characters.")
          @NoControlChars(message = "Request ID contains invalid characters.")
          String requestId,
      @NotNull(message = "Payment amount is required.")
          @DecimalMin(value = "0.01", message = "Payment amount must be greater than zero.")
          @Digits(
              integer = 10,
              fraction = 2,
              message = "Payment amount can have at most 2 decimals.")
          BigDecimal amount) {}

  public record SaleLineResponse(
      UUID id,
      UUID productId,
      String productName,
      String sku,
      BigDecimal unitPrice,
      int quantity,
      BigDecimal lineTotal) {}

  public record SalePaymentResponse(
      UUID id, String requestId, String paymentType, BigDecimal amount, Instant paidAt) {}

  public record SaleReceiptResponse(
      UUID id,
      String saleReference,
      String requestId,
      UUID customerId,
      String customerName,
      String customerPhone,
      BigDecimal totalAmount,
      BigDecimal initialPaidAmount,
      BigDecimal amountPaid,
      BigDecimal balanceDue,
      LocalDate dueDate,
      boolean overdue,
      LocalDate businessDate,
      Instant createdAt,
      List<SaleLineResponse> lines,
      List<SalePaymentResponse> laterPayments) {}

  public record SaleSummaryResponse(
      UUID id,
      String saleReference,
      UUID customerId,
      String customerName,
      BigDecimal totalAmount,
      BigDecimal initialPaidAmount,
      BigDecimal amountPaid,
      BigDecimal balanceDue,
      LocalDate dueDate,
      boolean overdue,
      int lineCount,
      int totalUnits,
      Instant createdAt) {}

  public record RevisedLineInfo(
      UUID productId,
      String productName,
      String sku,
      BigDecimal currentUnitPrice,
      int quantity,
      BigDecimal lineTotal) {}

  public record PriceChangedDetails(
      List<RevisedLineInfo> revisedItems, BigDecimal revisedTotal) {}

  public record InsufficientStockItem(
      UUID productId,
      String productName,
      String sku,
      int requestedQuantity,
      int availableStock) {}

  public record InsufficientStockDetails(List<InsufficientStockItem> insufficientItems) {}
}
