package com.bizpilot.common;

import java.util.Map;

public record ApiError(
    String code, String message, Map<String, String> fieldErrors, Object details) {
  public ApiError(String code, String message) {
    this(code, message, Map.of(), null);
  }

  public ApiError(String code, String message, Map<String, String> fieldErrors) {
    this(code, message, fieldErrors, null);
  }
}
