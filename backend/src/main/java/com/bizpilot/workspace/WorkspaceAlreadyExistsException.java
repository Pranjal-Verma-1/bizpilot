package com.bizpilot.workspace;

public class WorkspaceAlreadyExistsException extends RuntimeException {
  public WorkspaceAlreadyExistsException(String message) {
    super(message);
  }
}
