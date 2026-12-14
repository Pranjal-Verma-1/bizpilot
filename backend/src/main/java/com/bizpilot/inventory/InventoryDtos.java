package com.bizpilot.inventory;

import com.bizpilot.validation.NoControlChars;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class InventoryDtos {
  private InventoryDtos() {}

  public enum ProductStatus {
    OUT_OF_STOCK,
    LOW_STOCK,
    IN_STOCK
  }

  public record CreateProductRequest(
      @NotBlank(message = "Product name is required.")
          @Size(max = 160, message = "Product name must be at most 160 characters.")
          @NoControlChars(message = "Product name contains invalid characters.")
          String name,
      @NotBlank(message = "SKU is required.")
          @Size(max = 64, message = "SKU must be at most 64 characters.")
          @NoControlChars(message = "SKU contains invalid characters.")
          String sku,
      @NotNull(message = "Selling price is required.")
          @DecimalMin(value = "0.00", message = "Selling price cannot be negative.")
          @Digits(integer = 10, fraction = 2, message = "Selling price can have at most 2 decimals.")
          BigDecimal sellingPrice,
      @NotNull(message = "Opening stock is required.")
          @Min(value = 0, message = "Opening stock cannot be negative.")
          @Max(value = 1_000_000, message = "Opening stock must be at most 1,000,000 units.")
          Integer openingStock,
      @NotNull(message = "Low-stock threshold is required.")
          @Min(value = 0, message = "Low-stock threshold cannot be negative.")
          @Max(value = 1_000_000, message = "Low-stock threshold must be at most 1,000,000 units.")
          Integer lowStockThreshold,
      UUID preferredSupplierId) {
    public CreateProductRequest(
        String name,
        String sku,
        BigDecimal sellingPrice,
        Integer openingStock,
        Integer lowStockThreshold) {
      this(name, sku, sellingPrice, openingStock, lowStockThreshold, null);
    }
  }

  public record UpdateProductRequest(
      @NotBlank(message = "Product name is required.")
          @Size(max = 160, message = "Product name must be at most 160 characters.")
          @NoControlChars(message = "Product name contains invalid characters.")
          String name,
      @NotBlank(message = "SKU is required.")
          @Size(max = 64, message = "SKU must be at most 64 characters.")
          @NoControlChars(message = "SKU contains invalid characters.")
          String sku,
      @NotNull(message = "Selling price is required.")
          @DecimalMin(value = "0.00", message = "Selling price cannot be negative.")
          @Digits(integer = 10, fraction = 2, message = "Selling price can have at most 2 decimals.")
          BigDecimal sellingPrice,
      @NotNull(message = "Low-stock threshold is required.")
          @Min(value = 0, message = "Low-stock threshold cannot be negative.")
          @Max(value = 1_000_000, message = "Low-stock threshold must be at most 1,000,000 units.")
          Integer lowStockThreshold,
      UUID preferredSupplierId) {
    public UpdateProductRequest(
        String name, String sku, BigDecimal sellingPrice, Integer lowStockThreshold) {
      this(name, sku, sellingPrice, lowStockThreshold, null);
    }
  }

  public record AdjustStockRequest(
      @NotNull(message = "Adjustment quantity is required.")
          @Min(value = -1_000_000, message = "Adjustment quantity exceeds allowed range.")
          @Max(value = 1_000_000, message = "Adjustment quantity exceeds allowed range.")
          Integer delta,
      @NotBlank(message = "Reason is required.")
          @Size(max = 200, message = "Reason must be at most 200 characters.")
          @NoControlChars(message = "Reason contains invalid characters.")
          String reason) {}

  public record ProductResponse(
      UUID id,
      String name,
      String sku,
      BigDecimal sellingPrice,
      int stockOnHand,
      int lowStockThreshold,
      ProductStatus status,
      UUID preferredSupplierId,
      String preferredSupplierName,
      Instant createdAt,
      Instant updatedAt) {}

  public record StockMovementResponse(
      UUID id,
      String movementType,
      UUID saleId,
      int quantityDelta,
      int balanceBefore,
      int balanceAfter,
      String reason,
      Instant createdAt) {}

  public record InventoryListResponse(
      long totalProducts, long needsAttentionCount, List<ProductResponse> products) {}

  public record AdjustStockResponse(ProductResponse product, StockMovementResponse movement) {}
}
