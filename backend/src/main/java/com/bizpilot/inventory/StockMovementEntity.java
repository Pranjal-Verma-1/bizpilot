package com.bizpilot.inventory;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "stock_movements")
public class StockMovementEntity {

  public static final String TYPE_OPENING_STOCK = "OPENING_STOCK";
  public static final String TYPE_ADJUSTMENT = "ADJUSTMENT";
  public static final String TYPE_SALE = "SALE";

  @Id
  private UUID id;

  @Column(name = "workspace_id", nullable = false)
  private UUID workspaceId;

  @Column(name = "product_id", nullable = false)
  private UUID productId;

  @Column(name = "sale_id")
  private UUID saleId;

  @Column(name = "movement_type", nullable = false, length = 32)
  private String movementType;

  @Column(name = "quantity_delta", nullable = false)
  private int quantityDelta;

  @Column(name = "balance_before", nullable = false)
  private int balanceBefore;

  @Column(name = "balance_after", nullable = false)
  private int balanceAfter;

  @Column(name = "reason", nullable = false, length = 200)
  private String reason;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  protected StockMovementEntity() {}

  public StockMovementEntity(
      UUID id,
      UUID workspaceId,
      UUID productId,
      String movementType,
      int quantityDelta,
      int balanceBefore,
      int balanceAfter,
      String reason) {
    this(id, workspaceId, productId, null, movementType, quantityDelta, balanceBefore, balanceAfter, reason);
  }

  public StockMovementEntity(
      UUID id,
      UUID workspaceId,
      UUID productId,
      UUID saleId,
      String movementType,
      int quantityDelta,
      int balanceBefore,
      int balanceAfter,
      String reason) {
    this.id = id;
    this.workspaceId = workspaceId;
    this.productId = productId;
    this.saleId = saleId;
    this.movementType = movementType;
    this.quantityDelta = quantityDelta;
    this.balanceBefore = balanceBefore;
    this.balanceAfter = balanceAfter;
    this.reason = reason;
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

  public UUID getProductId() {
    return productId;
  }

  public UUID getSaleId() {
    return saleId;
  }

  public String getMovementType() {
    return movementType;
  }

  public int getQuantityDelta() {
    return quantityDelta;
  }

  public int getBalanceBefore() {
    return balanceBefore;
  }

  public int getBalanceAfter() {
    return balanceAfter;
  }

  public String getReason() {
    return reason;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
