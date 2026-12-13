package com.bizpilot.workspace;

import com.bizpilot.security.BizPilotUserDetails;
import com.bizpilot.workspace.WorkspaceDtos.CreateWorkspaceRequest;
import com.bizpilot.workspace.WorkspaceDtos.WorkspaceDetailResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/workspaces")
public class WorkspaceController {

  private final WorkspaceService workspaceService;

  public WorkspaceController(WorkspaceService workspaceService) {
    this.workspaceService = workspaceService;
  }

  @PostMapping
  public ResponseEntity<WorkspaceDetailResponse> createWorkspace(
      @AuthenticationPrincipal BizPilotUserDetails principal,
      @Valid @RequestBody CreateWorkspaceRequest request) {
    WorkspaceDetailResponse created =
        workspaceService.createWorkspace(principal.getUserId(), request);
    return ResponseEntity.status(HttpStatus.CREATED).body(created);
  }

  @GetMapping("/current")
  public ResponseEntity<WorkspaceDetailResponse> getCurrentWorkspace(
      @AuthenticationPrincipal BizPilotUserDetails principal) {
    return ResponseEntity.ok(workspaceService.getCurrentWorkspace(principal.getUserId()));
  }

  @GetMapping("/{workspaceId}")
  public ResponseEntity<WorkspaceDetailResponse> getWorkspaceById(
      @PathVariable UUID workspaceId, @AuthenticationPrincipal BizPilotUserDetails principal) {
    return ResponseEntity.ok(
        workspaceService.getWorkspaceById(workspaceId, principal.getUserId()));
  }
}
