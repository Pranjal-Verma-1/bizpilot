package com.bizpilot.workspace;

import com.bizpilot.validation.NoControlChars;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

public final class WorkspaceDtos {
  private WorkspaceDtos() {}

  public record CreateWorkspaceRequest(
      @NotBlank(message = "Business name is required.")
          @Size(max = 140, message = "Business name must be at most 140 characters.")
          @NoControlChars(message = "Business name contains invalid characters.")
          String businessName) {}

  public record WorkspaceSummary(UUID id, String businessName, Instant createdAt) {}

  public record WorkspaceDetailResponse(
      UUID id,
      String businessName,
      String ownerName,
      String ownerEmail,
      long itemsTracked,
      Instant createdAt) {}
}
