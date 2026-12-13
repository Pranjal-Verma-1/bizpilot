package com.bizpilot.workspace;

import com.bizpilot.inventory.ProductRepository;
import com.bizpilot.user.UserEntity;
import com.bizpilot.user.UserRepository;
import com.bizpilot.workspace.WorkspaceDtos.CreateWorkspaceRequest;
import com.bizpilot.workspace.WorkspaceDtos.WorkspaceDetailResponse;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WorkspaceService {

  private final WorkspaceRepository workspaceRepository;
  private final UserRepository userRepository;
  private final ProductRepository productRepository;

  public WorkspaceService(
      WorkspaceRepository workspaceRepository,
      UserRepository userRepository,
      ProductRepository productRepository) {
    this.workspaceRepository = workspaceRepository;
    this.userRepository = userRepository;
    this.productRepository = productRepository;
  }

  @Transactional
  public WorkspaceDetailResponse createWorkspace(UUID ownerId, CreateWorkspaceRequest request) {
    if (workspaceRepository.existsByOwnerId(ownerId)) {
      throw new WorkspaceAlreadyExistsException("This account already has a workspace.");
    }

    UserEntity owner =
        userRepository
            .findById(ownerId)
            .orElseThrow(() -> new WorkspaceAccessDeniedException("Account not found."));

    WorkspaceEntity saved;
    try {
      WorkspaceEntity workspace =
          new WorkspaceEntity(UUID.randomUUID(), owner, request.businessName().trim());
      saved = workspaceRepository.saveAndFlush(workspace);
    } catch (DataIntegrityViolationException ex) {
      throw new WorkspaceAlreadyExistsException("This account already has a workspace.");
    }

    return toDetail(saved);
  }

  @Transactional(readOnly = true)
  public WorkspaceDetailResponse getCurrentWorkspace(UUID ownerId) {
    WorkspaceEntity workspace =
        workspaceRepository
            .findByOwnerIdWithOwner(ownerId)
            .orElseThrow(
                () -> new WorkspaceNotFoundException("No workspace has been created yet."));
    return toDetail(workspace);
  }

  @Transactional(readOnly = true)
  public WorkspaceEntity requireOwnedWorkspace(UUID workspaceId, UUID requesterId) {
    WorkspaceEntity workspace =
        workspaceRepository
            .findById(workspaceId)
            .orElseThrow(() -> new WorkspaceNotFoundException("Workspace not found."));

    if (!requesterId.equals(workspace.getOwnerId())) {
      throw new WorkspaceAccessDeniedException("You do not have access to this workspace.");
    }
    return workspace;
  }

  @Transactional(readOnly = true)
  public WorkspaceDetailResponse getWorkspaceById(UUID workspaceId, UUID requesterId) {
    WorkspaceEntity workspace =
        workspaceRepository
            .findByIdWithOwner(workspaceId)
            .orElseThrow(() -> new WorkspaceNotFoundException("Workspace not found."));

    if (!requesterId.equals(workspace.getOwnerId())) {
      throw new WorkspaceAccessDeniedException("You do not have access to this workspace.");
    }
    return toDetail(workspace);
  }

  private WorkspaceDetailResponse toDetail(WorkspaceEntity workspace) {
    long itemsTracked = productRepository.countByWorkspaceId(workspace.getId());
    return new WorkspaceDetailResponse(
        workspace.getId(),
        workspace.getBusinessName(),
        workspace.getOwner().getFullName(),
        workspace.getOwner().getEmail(),
        itemsTracked,
        workspace.getCreatedAt());
  }
}
