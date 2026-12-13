package com.bizpilot.sales;

public class DuplicateRequestIdConflictException extends RuntimeException {
  public DuplicateRequestIdConflictException(String message) {
    super(message);
  }
}
