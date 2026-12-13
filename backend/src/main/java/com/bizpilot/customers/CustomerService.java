package com.bizpilot.customers;

import com.bizpilot.common.BusinessDateUtils;
import com.bizpilot.customers.CustomerDtos.CreateCustomerRequest;
import com.bizpilot.customers.CustomerDtos.CustomerDetailResponse;
import com.bizpilot.customers.CustomerDtos.CustomerReceiptSummary;
import com.bizpilot.customers.CustomerDtos.CustomerSummaryResponse;
import com.bizpilot.customers.CustomerDtos.UpdateCustomerRequest;
import com.bizpilot.sales.SaleEntity;
import com.bizpilot.sales.SaleRepository;
import com.bizpilot.workspace.WorkspaceEntity;
import com.bizpilot.workspace.WorkspaceService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CustomerService {

  private final WorkspaceService workspaceService;
  private final CustomerRepository customerRepository;
  private final SaleRepository saleRepository;
  private final Clock clock;

  public CustomerService(
      WorkspaceService workspaceService,
      CustomerRepository customerRepository,
      SaleRepository saleRepository,
      Clock clock) {
    this.workspaceService = workspaceService;
    this.customerRepository = customerRepository;
    this.saleRepository = saleRepository;
    this.clock = clock;
  }

  @Transactional(readOnly = true)
  public List<CustomerSummaryResponse> listCustomers(UUID workspaceId, UUID requesterId, String q) {
    return listCustomers(workspaceId, requesterId, q, BusinessDateUtils.today(clock));
  }

  @Transactional(readOnly = true)
  public List<CustomerSummaryResponse> listCustomers(
      UUID workspaceId, UUID requesterId, String q, LocalDate businessDate) {
    WorkspaceEntity workspace = workspaceService.requireOwnedWorkspace(workspaceId, requesterId);
    UUID scopedWorkspaceId = workspace.getId();

    List<CustomerEntity> customers =
        customerRepository.findAllByWorkspaceIdOrderByNameAscCreatedAtAsc(scopedWorkspaceId);
    String normalizedQuery = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);

    List<SaleEntity> openSales =
        saleRepository.findAllByWorkspaceIdAndCustomerIdIsNotNullAndBalanceDueGreaterThan(
            scopedWorkspaceId, BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));

    Map<UUID, BalanceAccumulator> balancesByCustomer = new HashMap<>();
    for (SaleEntity sale : openSales) {
      BalanceAccumulator acc =
          balancesByCustomer.computeIfAbsent(sale.getCustomerId(), k -> new BalanceAccumulator());
      acc.addSale(sale, businessDate);
    }

    return customers.stream()
        .filter(c -> matchesQuery(c, normalizedQuery))
        .map(
            c -> {
              BalanceAccumulator acc = balancesByCustomer.get(c.getId());
              return toSummary(c, acc, businessDate);
            })
        .toList();
  }

  @Transactional
  public CustomerSummaryResponse createCustomer(
      UUID workspaceId, UUID requesterId, CreateCustomerRequest request) {
    WorkspaceEntity workspace = workspaceService.requireOwnedWorkspace(workspaceId, requesterId);
    UUID scopedWorkspaceId = workspace.getId();

    CustomerEntity customer =
        new CustomerEntity(
            UUID.randomUUID(),
            scopedWorkspaceId,
            request.name().trim(),
            normalizePhone(request.phone()));
    CustomerEntity saved = customerRepository.saveAndFlush(customer);
    return toSummary(saved, null, BusinessDateUtils.today(clock));
  }

  @Transactional
  public CustomerSummaryResponse updateCustomer(
      UUID workspaceId, UUID customerId, UUID requesterId, UpdateCustomerRequest request) {
    WorkspaceEntity workspace = workspaceService.requireOwnedWorkspace(workspaceId, requesterId);
    UUID scopedWorkspaceId = workspace.getId();

    CustomerEntity customer =
        customerRepository
            .findByIdAndWorkspaceId(customerId, scopedWorkspaceId)
            .orElseThrow(() -> new CustomerNotFoundException("Customer not found."));

    customer.setName(request.name().trim());
    customer.setPhone(normalizePhone(request.phone()));
    CustomerEntity saved = customerRepository.saveAndFlush(customer);

    LocalDate businessDate = BusinessDateUtils.today(clock);
    List<SaleEntity> sales =
        saleRepository.findAllByWorkspaceIdAndCustomerIdOrderByCreatedAtDesc(
            scopedWorkspaceId, customerId);
    BalanceAccumulator acc = new BalanceAccumulator();
    for (SaleEntity sale : sales) {
      if (sale.getBalanceDue().compareTo(BigDecimal.ZERO) > 0) {
        acc.addSale(sale, businessDate);
      }
    }
    return toSummary(saved, acc, businessDate);
  }

  @Transactional(readOnly = true)
  public CustomerDetailResponse getCustomerDetail(
      UUID workspaceId, UUID customerId, UUID requesterId) {
    return getCustomerDetail(
        workspaceId, customerId, requesterId, BusinessDateUtils.today(clock));
  }

  @Transactional(readOnly = true)
  public CustomerDetailResponse getCustomerDetail(
      UUID workspaceId, UUID customerId, UUID requesterId, LocalDate businessDate) {
    WorkspaceEntity workspace = workspaceService.requireOwnedWorkspace(workspaceId, requesterId);
    UUID scopedWorkspaceId = workspace.getId();

    CustomerEntity customer =
        customerRepository
            .findByIdAndWorkspaceId(customerId, scopedWorkspaceId)
            .orElseThrow(() -> new CustomerNotFoundException("Customer not found."));

    List<SaleEntity> sales =
        saleRepository.findAllByWorkspaceIdAndCustomerIdOrderByCreatedAtDesc(
            scopedWorkspaceId, customerId);

    BigDecimal totalOutstanding = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    BigDecimal overdueAmount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    List<CustomerReceiptSummary> openReceipts = new ArrayList<>();
    List<CustomerReceiptSummary> settledReceipts = new ArrayList<>();

    for (SaleEntity sale : sales) {
      boolean overdue =
          BusinessDateUtils.isOverdue(sale.getBalanceDue(), sale.getDueDate(), businessDate);
      CustomerReceiptSummary item =
          new CustomerReceiptSummary(
              sale.getId(),
              sale.getSaleReference(),
              sale.getTotalAmount(),
              sale.getInitialPaidAmount(),
              sale.getAmountPaid(),
              sale.getBalanceDue(),
              sale.getDueDate(),
              overdue,
              sale.getCreatedAt());

      if (sale.getBalanceDue().compareTo(BigDecimal.ZERO) > 0) {
        totalOutstanding = totalOutstanding.add(sale.getBalanceDue());
        if (overdue) {
          overdueAmount = overdueAmount.add(sale.getBalanceDue());
        }
        openReceipts.add(item);
      } else {
        settledReceipts.add(item);
      }
    }

    openReceipts.sort(
        Comparator.comparing(CustomerReceiptSummary::overdue)
            .reversed()
            .thenComparing(
                CustomerReceiptSummary::dueDate,
                Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(CustomerReceiptSummary::createdAt, Comparator.reverseOrder()));

    return new CustomerDetailResponse(
        customer.getId(),
        customer.getName(),
        customer.getPhone(),
        businessDate,
        totalOutstanding,
        overdueAmount,
        openReceipts,
        settledReceipts);
  }

  private static String normalizePhone(String phone) {
    if (phone == null) {
      return null;
    }
    String trimmed = phone.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  private static boolean matchesQuery(CustomerEntity customer, String query) {
    if (query.isEmpty()) {
      return true;
    }
    if (customer.getName().toLowerCase(Locale.ROOT).contains(query)) {
      return true;
    }
    return customer.getPhone() != null
        && customer.getPhone().toLowerCase(Locale.ROOT).contains(query);
  }

  private static CustomerSummaryResponse toSummary(
      CustomerEntity customer, BalanceAccumulator acc, LocalDate businessDate) {
    BigDecimal zero = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    return new CustomerSummaryResponse(
        customer.getId(),
        customer.getName(),
        customer.getPhone(),
        acc != null ? acc.totalOutstanding : zero,
        acc != null ? acc.overdueAmount : zero,
        acc != null ? acc.openReceiptsCount : 0,
        acc != null ? acc.overdueReceiptsCount : 0,
        businessDate,
        customer.getCreatedAt(),
        customer.getUpdatedAt());
  }

  private static final class BalanceAccumulator {
    BigDecimal totalOutstanding = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    BigDecimal overdueAmount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    int openReceiptsCount = 0;
    int overdueReceiptsCount = 0;

    void addSale(SaleEntity sale, LocalDate businessDate) {
      totalOutstanding = totalOutstanding.add(sale.getBalanceDue());
      openReceiptsCount++;
      if (BusinessDateUtils.isOverdue(sale.getBalanceDue(), sale.getDueDate(), businessDate)) {
        overdueAmount = overdueAmount.add(sale.getBalanceDue());
        overdueReceiptsCount++;
      }
    }
  }
}
