package com.bizpilot.assistant;

public class InvalidAssistantRequestException extends RuntimeException {
  public InvalidAssistantRequestException(String message) {
    super(message);
  }
}
