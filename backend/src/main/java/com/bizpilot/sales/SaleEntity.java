package com.bizpilot.sales;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "sales")
public class SaleEntity {

  @Id
  private UUID id;

  @Column(name = "workspace_id", nullable = false)
  private UUID workspaceId;

  @Column(name = "customer_id")
  private UUID customerId;

  @Column(name = "request_id", nullable = false, length = 120)
  private String requestId;

  @Column(name = "sale_reference", nullable = false, length = 40)
  private String saleReference;

  @Column(name = "total_amount", nullable = false, precision = 12, scale = 2)
  private BigDecimal totalAmount;

  @Column(name = "initial_paid_amount", nullable = false, precision = 12, scale = 2)
  private BigDecimal initialPaidAmount;

  @Column(name = "amount_paid", nullable = false, precision = 12, scale = 2)
  private BigDecimal amountPaid;

  @Column(name = "balance_due", nullable = false, precision = 12, scale = 2)
  private BigDecimal balanceDue;

  @Column(name = "due_date")
  private LocalDate dueDate;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  protected SaleEntity() {}

  public SaleEntity(
      UUID id,
      UUID workspaceId,
      UUID customerId,
      String requestId,
      String saleReference,
      BigDecimal totalAmount,
      BigDecimal initialPaidAmount,
      BigDecimal amountPaid,
      BigDecimal balanceDue,
      LocalDate dueDate) {
    this.id = id;
    this.workspaceId = workspaceId;
    this.customerId = customerId;
    this.requestId = requestId;
    this.saleReference = saleReference;
    this.totalAmount = totalAmount;
    this.initialPaidAmount = initialPaidAmount;
    this.amountPaid = amountPaid;
    this.balanceDue = balanceDue;
    this.dueDate = dueDate;
  }

  @PrePersist
  void onCreate() {
    if (id == null) {
      id = UUID.randomUUID();
    }
    if (createdAt == null) {
      createdAt = Instant.now();
    }
  }

  public UUID getId() {
    return id;
  }

  public UUID getWorkspaceId() {
    return workspaceId;
  }

  public UUID getCustomerId() {
    return customerId;
  }

  public String getRequestId() {
    return requestId;
  }

  public String getSaleReference() {
    return saleReference;
  }

  public BigDecimal getTotalAmount() {
    return totalAmount;
  }

  public BigDecimal getInitialPaidAmount() {
    return initialPaidAmount;
  }

  public BigDecimal getAmountPaid() {
    return amountPaid;
  }

  public void setAmountPaid(BigDecimal amountPaid) {
    this.amountPaid = amountPaid;
  }

  public BigDecimal getBalanceDue() {
    return balanceDue;
  }

  public void setBalanceDue(BigDecimal balanceDue) {
    this.balanceDue = balanceDue;
  }

  public LocalDate getDueDate() {
    return dueDate;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(Instant createdAt) {
    this.createdAt = createdAt;
  }
}
