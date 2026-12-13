package com.bizpilot.sales;

public class InvalidSalePaymentException extends RuntimeException {
  public InvalidSalePaymentException(String message) {
    super(message);
  }
}
