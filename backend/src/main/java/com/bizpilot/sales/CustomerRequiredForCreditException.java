package com.bizpilot.sales;

public class CustomerRequiredForCreditException extends RuntimeException {
  public CustomerRequiredForCreditException(String message) {
    super(message);
  }
}
