package com.bizpilot.workspace;

public class WorkspaceNotFoundException extends RuntimeException {
  public WorkspaceNotFoundException(String message) {
    super(message);
  }
}
