package com.bizpilot.assistant;

import com.bizpilot.assistant.AssistantDtos.AskRequest;
import com.bizpilot.assistant.AssistantDtos.AskResponse;
import com.bizpilot.security.BizPilotUserDetails;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/workspaces/{workspaceId}/assistant")
public class AssistantController {

  private final AssistantService assistantService;

  public AssistantController(AssistantService assistantService) {
    this.assistantService = assistantService;
  }

  @PostMapping("/ask")
  public ResponseEntity<AskResponse> ask(
      @PathVariable UUID workspaceId,
      @Valid @RequestBody AskRequest request,
      @AuthenticationPrincipal BizPilotUserDetails principal) {
    return ResponseEntity.ok(assistantService.ask(workspaceId, principal.getUserId(), request));
  }
}
