package com.bizpilot.auth;

import com.bizpilot.validation.NoControlChars;
import com.bizpilot.workspace.WorkspaceDtos.WorkspaceSummary;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public final class AuthDtos {
  private AuthDtos() {}

  public record RegisterRequest(
      @NotBlank(message = "Full name is required.")
          @Size(max = 120, message = "Full name must be at most 120 characters.")
          @NoControlChars(message = "Full name contains invalid characters.")
          String fullName,
      @NotBlank(message = "Email is required.")
          @Email(message = "Enter a valid email address.")
          @Size(max = 255, message = "Email must be at most 255 characters.")
          @NoControlChars(message = "Email contains invalid characters.")
          String email,
      @NotBlank(message = "Password is required.")
          @Size(min = 8, max = 128, message = "Password must be between 8 and 128 characters.")
          @NoControlChars(message = "Password contains invalid control characters.")
          String password) {}

  public record LoginRequest(
      @NotBlank(message = "Email is required.")
          @Email(message = "Enter a valid email address.")
          @Size(max = 255, message = "Email must be at most 255 characters.")
          @NoControlChars(message = "Email contains invalid characters.")
          String email,
      @NotBlank(message = "Password is required.")
          @Size(max = 128, message = "Password must be at most 128 characters.")
          @NoControlChars(message = "Password contains invalid control characters.")
          String password) {}

  public record UserSummary(UUID id, String fullName, String email) {}

  public record AuthSessionResponse(UserSummary user, WorkspaceSummary workspace) {}
}
