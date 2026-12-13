package com.bizpilot.sales;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "sale_lines")
public class SaleLineEntity {

  @Id
  private UUID id;

  @Column(name = "workspace_id", nullable = false)
  private UUID workspaceId;

  @Column(name = "sale_id", nullable = false)
  private UUID saleId;

  @Column(name = "product_id", nullable = false)
  private UUID productId;

  @Column(name = "product_name", nullable = false, length = 160)
  private String productName;

  @Column(name = "sku", nullable = false, length = 64)
  private String sku;

  @Column(name = "unit_price", nullable = false, precision = 12, scale = 2)
  private BigDecimal unitPrice;

  @Column(name = "quantity", nullable = false)
  private int quantity;

  @Column(name = "line_total", nullable = false, precision = 12, scale = 2)
  private BigDecimal lineTotal;

  @Column(name = "line_order", nullable = false)
  private int lineOrder;

  protected SaleLineEntity() {}

  public SaleLineEntity(
      UUID id,
      UUID workspaceId,
      UUID saleId,
      UUID productId,
      String productName,
      String sku,
      BigDecimal unitPrice,
      int quantity,
      BigDecimal lineTotal,
      int lineOrder) {
    this.id = id;
    this.workspaceId = workspaceId;
    this.saleId = saleId;
    this.productId = productId;
    this.productName = productName;
    this.sku = sku;
    this.unitPrice = unitPrice;
    this.quantity = quantity;
    this.lineTotal = lineTotal;
    this.lineOrder = lineOrder;
  }

  @PrePersist
  void onCreate() {
    if (id == null) {
      id = UUID.randomUUID();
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

  public UUID getProductId() {
    return productId;
  }

  public String getProductName() {
    return productName;
  }

  public String getSku() {
    return sku;
  }

  public BigDecimal getUnitPrice() {
    return unitPrice;
  }

  public int getQuantity() {
    return quantity;
  }

  public BigDecimal getLineTotal() {
    return lineTotal;
  }

  public int getLineOrder() {
    return lineOrder;
  }
}
