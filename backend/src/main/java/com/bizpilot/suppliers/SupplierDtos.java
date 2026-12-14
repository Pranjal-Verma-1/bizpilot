package com.bizpilot.suppliers;

import com.bizpilot.inventory.InventoryDtos.ProductStatus;
import com.bizpilot.validation.NoControlChars;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class SupplierDtos {
  private SupplierDtos() {}

  public record CreateSupplierRequest(
      @NotBlank(message = "Supplier name is required.")
          @Size(max = 140, message = "Supplier name must be at most 140 characters.")
          @NoControlChars(message = "Supplier name contains invalid characters.")
          String name,
      @Size(max = 140, message = "Contact person must be at most 140 characters.")
          @NoControlChars(message = "Contact person contains invalid characters.")
          String contactPerson,
      @Size(max = 32, message = "Phone number must be at most 32 characters.")
          @NoControlChars(message = "Phone number contains invalid characters.")
          @Pattern(
              regexp = "^$|^[0-9+()\\-\\s./]{1,32}$",
              message = "Phone number contains invalid characters.")
          String phone,
      @Size(max = 400, message = "Notes must be at most 400 characters.")
          @NoControlChars(
              allowNewlines = true,
              message = "Notes contain invalid control characters.")
          String notes) {}

  public record UpdateSupplierRequest(
      @NotBlank(message = "Supplier name is required.")
          @Size(max = 140, message = "Supplier name must be at most 140 characters.")
          @NoControlChars(message = "Supplier name contains invalid characters.")
          String name,
      @Size(max = 140, message = "Contact person must be at most 140 characters.")
          @NoControlChars(message = "Contact person contains invalid characters.")
          String contactPerson,
      @Size(max = 32, message = "Phone number must be at most 32 characters.")
          @NoControlChars(message = "Phone number contains invalid characters.")
          @Pattern(
              regexp = "^$|^[0-9+()\\-\\s./]{1,32}$",
              message = "Phone number contains invalid characters.")
          String phone,
      @Size(max = 400, message = "Notes must be at most 400 characters.")
          @NoControlChars(
              allowNewlines = true,
              message = "Notes contain invalid control characters.")
          String notes) {}

  public record SupplierSummaryResponse(
      UUID id,
      String name,
      String contactPerson,
      String phone,
      String notes,
      long linkedProductsCount,
      Instant createdAt,
      Instant updatedAt) {}

  public record SupplierLinkedProductItem(
      UUID id,
      String name,
      String sku,
      BigDecimal sellingPrice,
      int stockOnHand,
      int lowStockThreshold,
      ProductStatus status) {}

  public record SupplierDetailResponse(
      UUID id,
      String name,
      String contactPerson,
      String phone,
      String notes,
      List<SupplierLinkedProductItem> linkedProducts,
      Instant createdAt,
      Instant updatedAt) {}
}
