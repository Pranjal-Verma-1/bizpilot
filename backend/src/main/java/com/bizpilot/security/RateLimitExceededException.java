package com.bizpilot.security;

public class RateLimitExceededException extends RuntimeException {

  private final long retryAfterSeconds;
  private final String scope;

  public RateLimitExceededException(long retryAfterSeconds, String scope, String message) {
    super(message);
    this.retryAfterSeconds = Math.max(1L, retryAfterSeconds);
    this.scope = scope;
  }

  public long getRetryAfterSeconds() {
    return retryAfterSeconds;
  }

  public String getScope() {
    return scope;
  }
}
