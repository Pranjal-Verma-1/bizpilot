package com.bizpilot.inventory;

import com.bizpilot.inventory.InventoryDtos.AdjustStockRequest;
import com.bizpilot.inventory.InventoryDtos.AdjustStockResponse;
import com.bizpilot.inventory.InventoryDtos.CreateProductRequest;
import com.bizpilot.inventory.InventoryDtos.InventoryListResponse;
import com.bizpilot.inventory.InventoryDtos.ProductResponse;
import com.bizpilot.inventory.InventoryDtos.StockMovementResponse;
import com.bizpilot.inventory.InventoryDtos.UpdateProductRequest;
import com.bizpilot.security.BizPilotUserDetails;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@RequestMapping("/api/workspaces/{workspaceId}/products")
public class InventoryController {

  private final InventoryService inventoryService;

  public InventoryController(InventoryService inventoryService) {
    this.inventoryService = inventoryService;
  }

  @GetMapping
  public ResponseEntity<InventoryListResponse> listProducts(
      @PathVariable UUID workspaceId,
      @RequestParam(name = "q", required = false)
          @Size(max = 160, message = "Search query must be at most 160 characters.")
          String query,
      @RequestParam(name = "attentionOnly", defaultValue = "false") boolean attentionOnly,
      @RequestParam(name = "supplierId", required = false)
          @Size(max = 64, message = "Supplier filter is too long.")
          String supplierId,
      @AuthenticationPrincipal BizPilotUserDetails principal) {
    return ResponseEntity.ok(
        inventoryService.listProducts(
            workspaceId, principal.getUserId(), query, attentionOnly, supplierId));
  }

  @PostMapping
  public ResponseEntity<ProductResponse> createProduct(
      @PathVariable UUID workspaceId,
      @Valid @RequestBody CreateProductRequest request,
      @AuthenticationPrincipal BizPilotUserDetails principal) {
    ProductResponse created =
        inventoryService.createProduct(workspaceId, principal.getUserId(), request);
    return ResponseEntity.status(HttpStatus.CREATED).body(created);
  }

  @PatchMapping("/{productId}")
  public ResponseEntity<ProductResponse> updateProduct(
      @PathVariable UUID workspaceId,
      @PathVariable UUID productId,
      @Valid @RequestBody UpdateProductRequest request,
      @AuthenticationPrincipal BizPilotUserDetails principal) {
    return ResponseEntity.ok(
        inventoryService.updateProduct(workspaceId, productId, principal.getUserId(), request));
  }

  @PostMapping("/{productId}/adjustments")
  public ResponseEntity<AdjustStockResponse> adjustStock(
      @PathVariable UUID workspaceId,
      @PathVariable UUID productId,
      @Valid @RequestBody AdjustStockRequest request,
      @AuthenticationPrincipal BizPilotUserDetails principal) {
    return ResponseEntity.ok(
        inventoryService.adjustStock(workspaceId, productId, principal.getUserId(), request));
  }

  @GetMapping("/{productId}/movements")
  public ResponseEntity<List<StockMovementResponse>> listMovements(
      @PathVariable UUID workspaceId,
      @PathVariable UUID productId,
      @AuthenticationPrincipal BizPilotUserDetails principal) {
    return ResponseEntity.ok(
        inventoryService.listMovements(workspaceId, productId, principal.getUserId()));
  }
}
