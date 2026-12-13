package com.bizpilot.sales;

public class SaleNotFoundException extends RuntimeException {
  public SaleNotFoundException(String message) {
    super(message);
  }
}
