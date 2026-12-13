package com.bizpilot.sales;

import com.bizpilot.sales.SaleDtos.InsufficientStockDetails;

public class SaleInsufficientStockException extends RuntimeException {
  private final InsufficientStockDetails details;

  public SaleInsufficientStockException(String message, InsufficientStockDetails details) {
    super(message);
    this.details = details;
  }

  public InsufficientStockDetails getDetails() {
    return details;
  }
}
