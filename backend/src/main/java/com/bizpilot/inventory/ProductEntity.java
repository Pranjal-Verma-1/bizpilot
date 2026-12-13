package com.bizpilot.inventory;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "products")
public class ProductEntity {

  @Id
  private UUID id;

  @Column(name = "workspace_id", nullable = false)
  private UUID workspaceId;

  @Column(name = "name", nullable = false, length = 160)
  private String name;

  @Column(name = "sku", nullable = false, length = 64)
  private String sku;

  @Column(name = "selling_price", nullable = false, precision = 12, scale = 2)
  private BigDecimal sellingPrice;

  @Column(name = "stock_on_hand", nullable = false)
  private int stockOnHand;

  @Column(name = "low_stock_threshold", nullable = false)
  private int lowStockThreshold;

  @Column(name = "preferred_supplier_id")
  private UUID preferredSupplierId;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected ProductEntity() {}

  public ProductEntity(
      UUID id,
      UUID workspaceId,
      String name,
      String sku,
      BigDecimal sellingPrice,
      int stockOnHand,
      int lowStockThreshold) {
    this(id, workspaceId, name, sku, sellingPrice, stockOnHand, lowStockThreshold, null);
  }

  public ProductEntity(
      UUID id,
      UUID workspaceId,
      String name,
      String sku,
      BigDecimal sellingPrice,
      int stockOnHand,
      int lowStockThreshold,
      UUID preferredSupplierId) {
    this.id = id;
    this.workspaceId = workspaceId;
    this.name = name;
    this.sku = sku;
    this.sellingPrice = sellingPrice;
    this.stockOnHand = stockOnHand;
    this.lowStockThreshold = lowStockThreshold;
    this.preferredSupplierId = preferredSupplierId;
  }

  @PrePersist
  void onCreate() {
    Instant now = Instant.now();
    if (id == null) {
      id = UUID.randomUUID();
    }
    if (createdAt == null) {
      createdAt = now;
    }
    if (updatedAt == null) {
      updatedAt = now;
    }
  }

  @PreUpdate
  void onUpdate() {
    updatedAt = Instant.now();
  }

  public UUID getId() {
    return id;
  }

  public UUID getWorkspaceId() {
    return workspaceId;
  }

  public String getName() {
    return name;
  }

  public String getSku() {
    return sku;
  }

  public BigDecimal getSellingPrice() {
    return sellingPrice;
  }

  public int getStockOnHand() {
    return stockOnHand;
  }

  public int getLowStockThreshold() {
    return lowStockThreshold;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  public UUID getPreferredSupplierId() {
    return preferredSupplierId;
  }

  public void updateDetails(
      String name, String sku, BigDecimal sellingPrice, int lowStockThreshold) {
    updateDetails(name, sku, sellingPrice, lowStockThreshold, this.preferredSupplierId);
  }

  public void updateDetails(
      String name,
      String sku,
      BigDecimal sellingPrice,
      int lowStockThreshold,
      UUID preferredSupplierId) {
    this.name = name;
    this.sku = sku;
    this.sellingPrice = sellingPrice;
    this.lowStockThreshold = lowStockThreshold;
    this.preferredSupplierId = preferredSupplierId;
    this.updatedAt = Instant.now();
  }

  public void setStockOnHand(int stockOnHand) {
    this.stockOnHand = stockOnHand;
    this.updatedAt = Instant.now();
  }
}
