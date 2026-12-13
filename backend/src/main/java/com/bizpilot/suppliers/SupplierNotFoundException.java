package com.bizpilot.suppliers;

public class SupplierNotFoundException extends RuntimeException {
  public SupplierNotFoundException(String message) {
    super(message);
  }
}
