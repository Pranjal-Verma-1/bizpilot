package com.bizpilot.sales;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "sale_payments")
public class SalePaymentEntity {

  public static final String TYPE_AT_SALE = "AT_SALE";
  public static final String TYPE_LATER_PAYMENT = "LATER_PAYMENT";

  @Id
  private UUID id;

  @Column(name = "workspace_id", nullable = false)
  private UUID workspaceId;

  @Column(name = "sale_id", nullable = false)
  private UUID saleId;

  @Column(name = "customer_id")
  private UUID customerId;

  @Column(name = "request_id", nullable = false, length = 160)
  private String requestId;

  @Column(name = "payment_type", nullable = false, length = 20)
  private String paymentType;

  @Column(nullable = false, precision = 12, scale = 2)
  private BigDecimal amount;

  @Column(name = "paid_at", nullable = false, updatable = false)
  private Instant paidAt;

  protected SalePaymentEntity() {}

  public SalePaymentEntity(
      UUID id,
      UUID workspaceId,
      UUID saleId,
      UUID customerId,
      String requestId,
      String paymentType,
      BigDecimal amount) {
    this.id = id;
    this.workspaceId = workspaceId;
    this.saleId = saleId;
    this.customerId = customerId;
    this.requestId = requestId;
    this.paymentType = paymentType;
    this.amount = amount;
  }

  @PrePersist
  void onCreate() {
    if (id == null) {
      id = UUID.randomUUID();
    }
    if (paidAt == null) {
      paidAt = Instant.now();
    }
  }

  public UUID getId() {
    return id;
  }

  public UUID getWorkspaceId() {
    return workspaceId;
  }

  public UUID getSaleId() {
    return saleId;
  }

  public UUID getCustomerId() {
    return customerId;
  }

  public String getRequestId() {
    return requestId;
  }

  public String getPaymentType() {
    return paymentType;
  }

  public BigDecimal getAmount() {
    return amount;
  }

  public Instant getPaidAt() {
    return paidAt;
  }

  public void setPaidAt(Instant paidAt) {
    this.paidAt = paidAt;
  }
}
