package com.bizpilot.suppliers;

import com.bizpilot.security.BizPilotUserDetails;
import com.bizpilot.suppliers.SupplierDtos.CreateSupplierRequest;
import com.bizpilot.suppliers.SupplierDtos.SupplierDetailResponse;
import com.bizpilot.suppliers.SupplierDtos.SupplierSummaryResponse;
import com.bizpilot.suppliers.SupplierDtos.UpdateSupplierRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/workspaces/{workspaceId}/suppliers")
public class SupplierController {

  private final SupplierService supplierService;

  public SupplierController(SupplierService supplierService) {
    this.supplierService = supplierService;
  }

  @GetMapping
  public ResponseEntity<List<SupplierSummaryResponse>> listSuppliers(
      @PathVariable UUID workspaceId,
      @RequestParam(name = "q", required = false) String query,
      @AuthenticationPrincipal BizPilotUserDetails principal) {
    return ResponseEntity.ok(
        supplierService.listSuppliers(workspaceId, principal.getUserId(), query));
  }

  @PostMapping
  public ResponseEntity<SupplierSummaryResponse> createSupplier(
      @PathVariable UUID workspaceId,
      @Valid @RequestBody CreateSupplierRequest request,
      @AuthenticationPrincipal BizPilotUserDetails principal) {
    SupplierSummaryResponse created =
        supplierService.createSupplier(workspaceId, principal.getUserId(), request);
    return ResponseEntity.status(HttpStatus.CREATED).body(created);
  }

  @GetMapping("/{supplierId}")
  public ResponseEntity<SupplierDetailResponse> getSupplierDetail(
      @PathVariable UUID workspaceId,
      @PathVariable UUID supplierId,
      @AuthenticationPrincipal BizPilotUserDetails principal) {
    return ResponseEntity.ok(
        supplierService.getSupplierDetail(workspaceId, supplierId, principal.getUserId()));
  }

  @PatchMapping("/{supplierId}")
  public ResponseEntity<SupplierSummaryResponse> updateSupplier(
      @PathVariable UUID workspaceId,
      @PathVariable UUID supplierId,
      @Valid @RequestBody UpdateSupplierRequest request,
      @AuthenticationPrincipal BizPilotUserDetails principal) {
    return ResponseEntity.ok(
        supplierService.updateSupplier(workspaceId, supplierId, principal.getUserId(), request));
  }
}
