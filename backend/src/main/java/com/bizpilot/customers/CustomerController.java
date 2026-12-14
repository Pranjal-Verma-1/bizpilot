package com.bizpilot.customers;

import com.bizpilot.customers.CustomerDtos.CreateCustomerRequest;
import com.bizpilot.customers.CustomerDtos.CustomerDetailResponse;
import com.bizpilot.customers.CustomerDtos.CustomerSummaryResponse;
import com.bizpilot.customers.CustomerDtos.UpdateCustomerRequest;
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
@RequestMapping("/api/workspaces/{workspaceId}/customers")
public class CustomerController {

  private final CustomerService customerService;

  public CustomerController(CustomerService customerService) {
    this.customerService = customerService;
  }

  @GetMapping
  public ResponseEntity<List<CustomerSummaryResponse>> listCustomers(
      @PathVariable UUID workspaceId,
      @RequestParam(required = false)
          @Size(max = 140, message = "Search query must be at most 140 characters.")
          String q,
      @AuthenticationPrincipal BizPilotUserDetails principal) {
    return ResponseEntity.ok(
        customerService.listCustomers(workspaceId, principal.getUserId(), q));
  }

  @PostMapping
  public ResponseEntity<CustomerSummaryResponse> createCustomer(
      @PathVariable UUID workspaceId,
      @Valid @RequestBody CreateCustomerRequest request,
      @AuthenticationPrincipal BizPilotUserDetails principal) {
    CustomerSummaryResponse created =
        customerService.createCustomer(workspaceId, principal.getUserId(), request);
    return ResponseEntity.status(HttpStatus.CREATED).body(created);
  }

  @GetMapping("/{customerId}")
  public ResponseEntity<CustomerDetailResponse> getCustomerDetail(
      @PathVariable UUID workspaceId,
      @PathVariable UUID customerId,
      @AuthenticationPrincipal BizPilotUserDetails principal) {
    return ResponseEntity.ok(
        customerService.getCustomerDetail(workspaceId, customerId, principal.getUserId()));
  }

  @PatchMapping("/{customerId}")
  public ResponseEntity<CustomerSummaryResponse> updateCustomer(
      @PathVariable UUID workspaceId,
      @PathVariable UUID customerId,
      @Valid @RequestBody UpdateCustomerRequest request,
      @AuthenticationPrincipal BizPilotUserDetails principal) {
    return ResponseEntity.ok(
        customerService.updateCustomer(workspaceId, customerId, principal.getUserId(), request));
  }
}
