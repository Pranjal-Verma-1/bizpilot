package com.bizpilot.sales;

public class ReceiptPaymentConflictException extends RuntimeException {
  private final String code;

  public ReceiptPaymentConflictException(String code, String message) {
    super(message);
    this.code = code;
  }

  public String getCode() {
    return code;
  }
}
