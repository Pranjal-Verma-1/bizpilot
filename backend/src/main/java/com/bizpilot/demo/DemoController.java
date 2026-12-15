package com.bizpilot.demo;

import com.bizpilot.assistant.AssistantDtos.AskResponse;
import com.bizpilot.assistant.AssistantDtos.AssistantLanguage;
import com.bizpilot.assistant.AssistantDtos.AssistantOperation;
import com.bizpilot.customers.CustomerDtos.CustomerDetailResponse;
import com.bizpilot.customers.CustomerDtos.CustomerSummaryResponse;
import com.bizpilot.inventory.InventoryDtos.InventoryListResponse;
import com.bizpilot.inventory.InventoryDtos.StockMovementResponse;
import com.bizpilot.overview.OverviewDtos.WorkspaceOverviewResponse;
import com.bizpilot.sales.SaleDtos.SaleReceiptResponse;
import com.bizpilot.sales.SaleDtos.SaleSummaryResponse;
import com.bizpilot.suppliers.SupplierDtos.SupplierDetailResponse;
import com.bizpilot.suppliers.SupplierDtos.SupplierSummaryResponse;
import com.bizpilot.workspace.WorkspaceDtos.WorkspaceDetailResponse;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Strictly read-only GET/HEAD endpoints for the anonymous /demo experience (Patel Stores). Never
 * creates sessions, database records, or Gemini provider requests.
 */
@RestController
@Validated
@RequestMapping("/api/demo")
public class DemoController {

  private final DemoWorkspaceService demoWorkspaceService;

  public DemoController(DemoWorkspaceService demoWorkspaceService) {
    this.demoWorkspaceService = demoWorkspaceService;
  }

  @GetMapping("/workspace")
  public WorkspaceDetailResponse workspace() {
    return demoWorkspaceService.getWorkspaceDetail();
  }

  @GetMapping("/overview")
  public WorkspaceOverviewResponse overview() {
    return demoWorkspaceService.getOverview();
  }

  @GetMapping("/products")
  public InventoryListResponse products(
      @RequestParam(required = false)
          @Size(max = 160, message = "Search query must be at most 160 characters.")
          String q,
      @RequestParam(defaultValue = "false") boolean needsAttention,
      @RequestParam(required = false)
          @Size(max = 64, message = "Supplier filter is too long.")
          String supplierFilter) {
    return demoWorkspaceService.listProducts(q, needsAttention, supplierFilter);
  }

  @GetMapping("/products/{productId}/movements")
  public List<StockMovementResponse> productMovements(@PathVariable UUID productId) {
    return demoWorkspaceService.listMovements(productId);
  }

  @GetMapping("/sales")
  public List<SaleSummaryResponse> sales() {
    return demoWorkspaceService.listRecentSales();
  }

  @GetMapping("/sales/{saleId}")
  public SaleReceiptResponse saleReceipt(@PathVariable UUID saleId) {
    return demoWorkspaceService.getSaleReceipt(saleId);
  }

  @GetMapping("/customers")
  public List<CustomerSummaryResponse> customers(
      @RequestParam(required = false)
          @Size(max = 160, message = "Search query must be at most 160 characters.")
          String q) {
    return demoWorkspaceService.listCustomers(q);
  }

  @GetMapping("/customers/{customerId}")
  public CustomerDetailResponse customerDetail(@PathVariable UUID customerId) {
    return demoWorkspaceService.getCustomerDetail(customerId);
  }

  @GetMapping("/suppliers")
  public List<SupplierSummaryResponse> suppliers(
      @RequestParam(required = false)
          @Size(max = 160, message = "Search query must be at most 160 characters.")
          String q) {
    return demoWorkspaceService.listSuppliers(q);
  }

  @GetMapping("/suppliers/{supplierId}")
  public SupplierDetailResponse supplierDetail(@PathVariable UUID supplierId) {
    return demoWorkspaceService.getSupplierDetail(supplierId);
  }

  @GetMapping("/assistant")
  public AskResponse ask(
      @RequestParam(required = false) AssistantOperation operation,
      @RequestParam(required = false) AssistantLanguage language) {
    return demoWorkspaceService.askAssistant(operation, language);
  }
}
