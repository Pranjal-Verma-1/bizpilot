package com.bizpilot.suppliers;

import com.bizpilot.inventory.InventoryService;
import com.bizpilot.inventory.ProductEntity;
import com.bizpilot.inventory.ProductRepository;
import com.bizpilot.suppliers.SupplierDtos.CreateSupplierRequest;
import com.bizpilot.suppliers.SupplierDtos.SupplierDetailResponse;
import com.bizpilot.suppliers.SupplierDtos.SupplierLinkedProductItem;
import com.bizpilot.suppliers.SupplierDtos.SupplierSummaryResponse;
import com.bizpilot.suppliers.SupplierDtos.UpdateSupplierRequest;
import com.bizpilot.workspace.WorkspaceEntity;
import com.bizpilot.workspace.WorkspaceService;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SupplierService {

  private final WorkspaceService workspaceService;
  private final SupplierRepository supplierRepository;
  private final ProductRepository productRepository;

  public SupplierService(
      WorkspaceService workspaceService,
      SupplierRepository supplierRepository,
      ProductRepository productRepository) {
    this.workspaceService = workspaceService;
    this.supplierRepository = supplierRepository;
    this.productRepository = productRepository;
  }

  @Transactional(readOnly = true)
  public List<SupplierSummaryResponse> listSuppliers(
      UUID workspaceId, UUID requesterId, String query) {
    WorkspaceEntity workspace = workspaceService.requireOwnedWorkspace(workspaceId, requesterId);
    UUID scopedWorkspaceId = workspace.getId();

    List<SupplierEntity> suppliers =
        supplierRepository.findAllByWorkspaceIdOrderByNameAscCreatedAtAsc(scopedWorkspaceId);
    String normalizedQuery = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);

    Map<UUID, Long> linkedCounts = new HashMap<>();
    for (ProductEntity product :
        productRepository.findAllByWorkspaceIdOrderByNameAscCreatedAtAsc(scopedWorkspaceId)) {
      if (product.getPreferredSupplierId() != null) {
        linkedCounts.merge(product.getPreferredSupplierId(), 1L, Long::sum);
      }
    }

    return suppliers.stream()
        .filter(s -> matchesQuery(s, normalizedQuery))
        .map(s -> toSummary(s, linkedCounts.getOrDefault(s.getId(), 0L)))
        .toList();
  }

  @Transactional
  public SupplierSummaryResponse createSupplier(
      UUID workspaceId, UUID requesterId, CreateSupplierRequest request) {
    WorkspaceEntity workspace = workspaceService.requireOwnedWorkspace(workspaceId, requesterId);
    UUID scopedWorkspaceId = workspace.getId();

    SupplierEntity supplier =
        new SupplierEntity(
            UUID.randomUUID(),
            scopedWorkspaceId,
            request.name().trim(),
            normalizeOptional(request.contactPerson()),
            normalizeOptional(request.phone()),
            normalizeOptional(request.notes()));
    SupplierEntity saved = supplierRepository.saveAndFlush(supplier);
    return toSummary(saved, 0L);
  }

  @Transactional
  public SupplierSummaryResponse updateSupplier(
      UUID workspaceId, UUID supplierId, UUID requesterId, UpdateSupplierRequest request) {
    WorkspaceEntity workspace = workspaceService.requireOwnedWorkspace(workspaceId, requesterId);
    UUID scopedWorkspaceId = workspace.getId();

    SupplierEntity supplier =
        supplierRepository
            .findByIdAndWorkspaceId(supplierId, scopedWorkspaceId)
            .orElseThrow(() -> new SupplierNotFoundException("Supplier not found."));

    supplier.setName(request.name().trim());
    supplier.setContactPerson(normalizeOptional(request.contactPerson()));
    supplier.setPhone(normalizeOptional(request.phone()));
    supplier.setNotes(normalizeOptional(request.notes()));
    SupplierEntity saved = supplierRepository.saveAndFlush(supplier);

    long linkedCount =
        productRepository
            .findAllByWorkspaceIdAndPreferredSupplierIdOrderByNameAscCreatedAtAsc(
                scopedWorkspaceId, supplierId)
            .size();
    return toSummary(saved, linkedCount);
  }

  @Transactional(readOnly = true)
  public SupplierDetailResponse getSupplierDetail(
      UUID workspaceId, UUID supplierId, UUID requesterId) {
    WorkspaceEntity workspace = workspaceService.requireOwnedWorkspace(workspaceId, requesterId);
    UUID scopedWorkspaceId = workspace.getId();

    SupplierEntity supplier =
        supplierRepository
            .findByIdAndWorkspaceId(supplierId, scopedWorkspaceId)
            .orElseThrow(() -> new SupplierNotFoundException("Supplier not found."));

    List<SupplierLinkedProductItem> linkedProducts =
        productRepository
            .findAllByWorkspaceIdAndPreferredSupplierIdOrderByNameAscCreatedAtAsc(
                scopedWorkspaceId, supplierId)
            .stream()
            .map(
                p ->
                    new SupplierLinkedProductItem(
                        p.getId(),
                        p.getName(),
                        p.getSku(),
                        p.getSellingPrice(),
                        p.getStockOnHand(),
                        p.getLowStockThreshold(),
                        InventoryService.computeStatus(
                            p.getStockOnHand(), p.getLowStockThreshold())))
            .toList();

    return new SupplierDetailResponse(
        supplier.getId(),
        supplier.getName(),
        supplier.getContactPerson(),
        supplier.getPhone(),
        supplier.getNotes(),
        linkedProducts,
        supplier.getCreatedAt(),
        supplier.getUpdatedAt());
  }

  private static String normalizeOptional(String raw) {
    if (raw == null) {
      return null;
    }
    String trimmed = raw.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  private static boolean matchesQuery(SupplierEntity supplier, String query) {
    if (query.isEmpty()) {
      return true;
    }
    if (supplier.getName().toLowerCase(Locale.ROOT).contains(query)) {
      return true;
    }
    if (supplier.getContactPerson() != null
        && supplier.getContactPerson().toLowerCase(Locale.ROOT).contains(query)) {
      return true;
    }
    return supplier.getPhone() != null
        && supplier.getPhone().toLowerCase(Locale.ROOT).contains(query);
  }

  private static SupplierSummaryResponse toSummary(SupplierEntity supplier, long linkedCount) {
    return new SupplierSummaryResponse(
        supplier.getId(),
        supplier.getName(),
        supplier.getContactPerson(),
        supplier.getPhone(),
        supplier.getNotes(),
        linkedCount,
        supplier.getCreatedAt(),
        supplier.getUpdatedAt());
  }
}
