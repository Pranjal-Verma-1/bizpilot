package com.bizpilot.customers;

import com.bizpilot.validation.NoControlChars;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class CustomerDtos {
  private CustomerDtos() {}

  public record CreateCustomerRequest(
      @NotBlank(message = "Customer name is required.")
          @Size(max = 140, message = "Customer name must be at most 140 characters.")
          @NoControlChars(message = "Customer name contains invalid characters.")
          String name,
      @Size(max = 32, message = "Phone number must be at most 32 characters.")
          @NoControlChars(message = "Phone number contains invalid characters.")
          @Pattern(
              regexp = "^$|^[0-9+()\\-\\s./]{1,32}$",
              message = "Phone number contains invalid characters.")
          String phone) {}

  public record UpdateCustomerRequest(
      @NotBlank(message = "Customer name is required.")
          @Size(max = 140, message = "Customer name must be at most 140 characters.")
          @NoControlChars(message = "Customer name contains invalid characters.")
          String name,
      @Size(max = 32, message = "Phone number must be at most 32 characters.")
          @NoControlChars(message = "Phone number contains invalid characters.")
          @Pattern(
              regexp = "^$|^[0-9+()\\-\\s./]{1,32}$",
              message = "Phone number contains invalid characters.")
          String phone) {}

  public record CustomerSummaryResponse(
      UUID id,
      String name,
      String phone,
      BigDecimal totalOutstanding,
      BigDecimal overdueAmount,
      int openReceiptsCount,
      int overdueReceiptsCount,
      LocalDate businessDate,
      Instant createdAt,
      Instant updatedAt) {}

  public record CustomerReceiptSummary(
      UUID saleId,
      String saleReference,
      BigDecimal totalAmount,
      BigDecimal initialPaidAmount,
      BigDecimal amountPaid,
      BigDecimal balanceDue,
      LocalDate dueDate,
      boolean overdue,
      Instant createdAt) {}

  public record CustomerDetailResponse(
      UUID id,
      String name,
      String phone,
      LocalDate businessDate,
      BigDecimal totalOutstanding,
      BigDecimal overdueAmount,
      List<CustomerReceiptSummary> openReceipts,
      List<CustomerReceiptSummary> settledReceipts) {}
}
