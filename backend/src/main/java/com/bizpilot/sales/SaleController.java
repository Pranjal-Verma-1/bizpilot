package com.bizpilot.sales;

import com.bizpilot.sales.SaleDtos.ConfirmSaleRequest;
import com.bizpilot.sales.SaleDtos.RecordPaymentRequest;
import com.bizpilot.sales.SaleDtos.SaleReceiptResponse;
import com.bizpilot.sales.SaleDtos.SaleSummaryResponse;
import com.bizpilot.security.BizPilotUserDetails;
import jakarta.validation.Valid;
import java.util.List;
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
@RequestMapping("/api/workspaces/{workspaceId}/sales")
public class SaleController {

  private final SaleService saleService;

  public SaleController(SaleService saleService) {
    this.saleService = saleService;
  }

  @PostMapping
  public ResponseEntity<SaleReceiptResponse> confirmPaidSale(
      @PathVariable UUID workspaceId,
      @Valid @RequestBody ConfirmSaleRequest request,
      @AuthenticationPrincipal BizPilotUserDetails principal) {
    SaleReceiptResponse receipt =
        saleService.confirmPaidSale(workspaceId, principal.getUserId(), request);
    return ResponseEntity.status(HttpStatus.CREATED).body(receipt);
  }

  @GetMapping
  public ResponseEntity<List<SaleSummaryResponse>> listRecentSales(
      @PathVariable UUID workspaceId, @AuthenticationPrincipal BizPilotUserDetails principal) {
    return ResponseEntity.ok(saleService.listRecentSales(workspaceId, principal.getUserId()));
  }

  @GetMapping("/{saleId}")
  public ResponseEntity<SaleReceiptResponse> getSaleReceipt(
      @PathVariable UUID workspaceId,
      @PathVariable UUID saleId,
      @AuthenticationPrincipal BizPilotUserDetails principal) {
    return ResponseEntity.ok(
        saleService.getSaleReceipt(workspaceId, saleId, principal.getUserId()));
  }

  @PostMapping("/{saleId}/payments")
  public ResponseEntity<SaleReceiptResponse> recordPayment(
      @PathVariable UUID workspaceId,
      @PathVariable UUID saleId,
      @Valid @RequestBody RecordPaymentRequest request,
      @AuthenticationPrincipal BizPilotUserDetails principal) {
    return ResponseEntity.ok(
        saleService.recordReceiptPayment(workspaceId, saleId, principal.getUserId(), request));
  }
}
