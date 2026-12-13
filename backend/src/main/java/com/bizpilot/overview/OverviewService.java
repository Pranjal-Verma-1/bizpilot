package com.bizpilot.overview;

import com.bizpilot.common.BusinessDateUtils;
import com.bizpilot.customers.CustomerEntity;
import com.bizpilot.customers.CustomerRepository;
import com.bizpilot.inventory.InventoryService;
import com.bizpilot.inventory.ProductEntity;
import com.bizpilot.inventory.ProductRepository;
import com.bizpilot.inventory.StockMovementEntity;
import com.bizpilot.inventory.StockMovementRepository;
import com.bizpilot.overview.OverviewDtos.ActivityEventType;
import com.bizpilot.overview.OverviewDtos.LowStockProductItem;
import com.bizpilot.overview.OverviewDtos.OverdueReceiptItem;
import com.bizpilot.overview.OverviewDtos.RecentActivityItem;
import com.bizpilot.overview.OverviewDtos.WorkspaceOverviewResponse;
import com.bizpilot.sales.SaleEntity;
import com.bizpilot.sales.SalePaymentEntity;
import com.bizpilot.sales.SalePaymentRepository;
import com.bizpilot.sales.SaleRepository;
import com.bizpilot.sales.SaleRepository.DailySaleTotals;
import com.bizpilot.workspace.WorkspaceEntity;
import com.bizpilot.workspace.WorkspaceService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OverviewService {

  private static final int MAX_LIST_ITEMS = 5;
  private static final int MAX_RECENT_ACTIVITY_ITEMS = 10;

  private final WorkspaceService workspaceService;
  private final ProductRepository productRepository;
  private final StockMovementRepository stockMovementRepository;
  private final SaleRepository saleRepository;
  private final SalePaymentRepository salePaymentRepository;
  private final CustomerRepository customerRepository;
  private final Clock clock;

  public OverviewService(
      WorkspaceService workspaceService,
      ProductRepository productRepository,
      StockMovementRepository stockMovementRepository,
      SaleRepository saleRepository,
      SalePaymentRepository salePaymentRepository,
      CustomerRepository customerRepository,
      Clock clock) {
    this.workspaceService = workspaceService;
    this.productRepository = productRepository;
    this.stockMovementRepository = stockMovementRepository;
    this.saleRepository = saleRepository;
    this.salePaymentRepository = salePaymentRepository;
    this.customerRepository = customerRepository;
    this.clock = clock;
  }

  @Transactional(readOnly = true)
  public WorkspaceOverviewResponse getWorkspaceOverview(UUID workspaceId, UUID requesterId) {
    WorkspaceEntity workspace = workspaceService.requireOwnedWorkspace(workspaceId, requesterId);
    UUID scopedWorkspaceId = workspace.getId();

    LocalDate businessDate = BusinessDateUtils.today(clock);
    Instant dayStart = businessDate.atStartOfDay(BusinessDateUtils.BUSINESS_ZONE).toInstant();
    Instant dayEnd =
        businessDate.plusDays(1).atStartOfDay(BusinessDateUtils.BUSINESS_ZONE).toInstant();

    DailySaleTotals dailySales =
        saleRepository.sumSalesForDay(scopedWorkspaceId, dayStart, dayEnd);
    BigDecimal salesTodayAmount =
        Optional.ofNullable(dailySales != null ? dailySales.getTotalAmount() : null)
            .orElse(BigDecimal.ZERO)
            .setScale(2, RoundingMode.HALF_UP);
    long salesTodayCount = dailySales != null ? dailySales.getSaleCount() : 0L;

    BigDecimal paymentsReceivedToday =
        Optional.ofNullable(
                salePaymentRepository.sumPaymentsReceivedForDay(
                    scopedWorkspaceId, dayStart, dayEnd))
            .orElse(BigDecimal.ZERO)
            .setScale(2, RoundingMode.HALF_UP);

    BigDecimal zero = BigDecimal.ZERO.setScale(2, RoundingMode.UNNECESSARY);
    List<SaleEntity> openSales =
        saleRepository.findAllByWorkspaceIdAndBalanceDueGreaterThan(scopedWorkspaceId, zero);

    BigDecimal outstandingNow = zero;
    BigDecimal overdueNow = zero;
    List<SaleEntity> overdueSales = new ArrayList<>();

    for (SaleEntity sale : openSales) {
      outstandingNow = outstandingNow.add(sale.getBalanceDue());
      if (BusinessDateUtils.isOverdue(sale.getBalanceDue(), sale.getDueDate(), businessDate)) {
        overdueNow = overdueNow.add(sale.getBalanceDue());
        overdueSales.add(sale);
      }
    }

    overdueSales.sort(
        Comparator.comparing(SaleEntity::getDueDate).thenComparing(SaleEntity::getCreatedAt));
    long totalOverdueReceipts = overdueSales.size();
    List<SaleEntity> topOverdue = overdueSales.stream().limit(MAX_LIST_ITEMS).toList();

    Map<UUID, String> customerNamesById = new HashMap<>();
    List<UUID> neededCustomerIds =
        topOverdue.stream().map(SaleEntity::getCustomerId).filter(Objects::nonNull).distinct().toList();
    if (!neededCustomerIds.isEmpty()) {
      for (CustomerEntity c : customerRepository.findAllById(neededCustomerIds)) {
        if (c.getWorkspaceId().equals(scopedWorkspaceId)) {
          customerNamesById.put(c.getId(), c.getName());
        }
      }
    }

    List<OverdueReceiptItem> overdueReceiptItems =
        topOverdue.stream()
            .map(
                s ->
                    new OverdueReceiptItem(
                        s.getId(),
                        s.getSaleReference(),
                        s.getCustomerId(),
                        s.getCustomerId() != null ? customerNamesById.get(s.getCustomerId()) : null,
                        s.getBalanceDue(),
                        s.getDueDate()))
            .toList();

    var productCounts = productRepository.summarizeCountsByWorkspaceId(scopedWorkspaceId);
    long totalProducts = productCounts != null ? productCounts.getTotalProducts() : 0L;
    long totalNeedsAttentionProducts =
        productCounts != null ? productCounts.getNeedsAttentionProducts() : 0L;
    List<ProductEntity> attentionProducts =
        productRepository.findTopNeedsAttentionByWorkspaceId(
            scopedWorkspaceId, PageRequest.of(0, MAX_LIST_ITEMS));
    List<LowStockProductItem> lowStockItems =
        attentionProducts.stream()
            .map(
                p ->
                    new LowStockProductItem(
                        p.getId(),
                        p.getName(),
                        p.getSku(),
                        p.getStockOnHand(),
                        p.getLowStockThreshold(),
                        InventoryService.computeStatus(
                            p.getStockOnHand(), p.getLowStockThreshold())))
            .toList();

    List<RecentActivityItem> recentActivity = buildRecentActivity(scopedWorkspaceId);

    return new WorkspaceOverviewResponse(
        businessDate,
        salesTodayAmount,
        salesTodayCount,
        paymentsReceivedToday,
        outstandingNow,
        overdueNow,
        totalProducts,
        totalNeedsAttentionProducts,
        lowStockItems,
        totalOverdueReceipts,
        overdueReceiptItems,
        recentActivity);
  }

  private List<RecentActivityItem> buildRecentActivity(UUID scopedWorkspaceId) {
    List<SaleEntity> recentSales =
        saleRepository.findTop10ByWorkspaceIdOrderByCreatedAtDescIdDesc(scopedWorkspaceId);
    List<SalePaymentEntity> recentLaterPayments =
        salePaymentRepository.findTop10ByWorkspaceIdAndPaymentTypeOrderByPaidAtDescIdDesc(
            scopedWorkspaceId, SalePaymentEntity.TYPE_LATER_PAYMENT);
    List<StockMovementEntity> recentAdjustments =
        stockMovementRepository.findTop10ByWorkspaceIdAndMovementTypeOrderByCreatedAtDescIdDesc(
            scopedWorkspaceId, StockMovementEntity.TYPE_ADJUSTMENT);

    record ActivityCandidate(
        ActivityEventType eventType,
        UUID eventId,
        Instant occurredAt,
        SaleEntity sale,
        SalePaymentEntity payment,
        StockMovementEntity adjustment) {}

    List<ActivityCandidate> candidates =
        new ArrayList<>(
            recentSales.size() + recentLaterPayments.size() + recentAdjustments.size());

    for (SaleEntity sale : recentSales) {
      candidates.add(
          new ActivityCandidate(
              ActivityEventType.SALE_RECORDED,
              sale.getId(),
              sale.getCreatedAt(),
              sale,
              null,
              null));
    }
    for (SalePaymentEntity payment : recentLaterPayments) {
      candidates.add(
          new ActivityCandidate(
              ActivityEventType.LATER_PAYMENT,
              payment.getId(),
              payment.getPaidAt(),
              null,
              payment,
              null));
    }
    for (StockMovementEntity movement : recentAdjustments) {
      candidates.add(
          new ActivityCandidate(
              ActivityEventType.STOCK_ADJUSTMENT,
              movement.getId(),
              movement.getCreatedAt(),
              null,
              null,
              movement));
    }

    candidates.sort(
        Comparator.comparing(ActivityCandidate::occurredAt)
            .reversed()
            .thenComparing(c -> c.eventType().ordinal())
            .thenComparing(ActivityCandidate::eventId, Comparator.reverseOrder()));

    List<ActivityCandidate> top = candidates.stream().limit(MAX_RECENT_ACTIVITY_ITEMS).toList();
    if (top.isEmpty()) {
      return List.of();
    }

    Map<UUID, String> saleReferencesById = new HashMap<>();
    for (SaleEntity s : recentSales) {
      saleReferencesById.put(s.getId(), s.getSaleReference());
    }
    List<UUID> missingSaleIds =
        top.stream()
            .map(ActivityCandidate::payment)
            .filter(Objects::nonNull)
            .map(SalePaymentEntity::getSaleId)
            .filter(id -> !saleReferencesById.containsKey(id))
            .distinct()
            .toList();
    if (!missingSaleIds.isEmpty()) {
      for (SaleEntity s : saleRepository.findAllById(missingSaleIds)) {
        if (s.getWorkspaceId().equals(scopedWorkspaceId)) {
          saleReferencesById.put(s.getId(), s.getSaleReference());
        }
      }
    }

    List<UUID> customerIds =
        top.stream()
            .map(
                c -> {
                  if (c.sale() != null) return c.sale().getCustomerId();
                  if (c.payment() != null) return c.payment().getCustomerId();
                  return null;
                })
            .filter(Objects::nonNull)
            .distinct()
            .toList();
    Map<UUID, String> customerNamesById = new HashMap<>();
    if (!customerIds.isEmpty()) {
      for (CustomerEntity c : customerRepository.findAllById(customerIds)) {
        if (c.getWorkspaceId().equals(scopedWorkspaceId)) {
          customerNamesById.put(c.getId(), c.getName());
        }
      }
    }

    List<UUID> productIds =
        top.stream()
            .map(ActivityCandidate::adjustment)
            .filter(Objects::nonNull)
            .map(StockMovementEntity::getProductId)
            .distinct()
            .toList();
    Map<UUID, ProductEntity> productsById = new HashMap<>();
    if (!productIds.isEmpty()) {
      for (ProductEntity p : productRepository.findAllById(productIds)) {
        if (p.getWorkspaceId().equals(scopedWorkspaceId)) {
          productsById.put(p.getId(), p);
        }
      }
    }

    List<RecentActivityItem> result = new ArrayList<>(top.size());
    for (ActivityCandidate c : top) {
      switch (c.eventType()) {
        case SALE_RECORDED -> {
          SaleEntity sale = c.sale();
          String customerName =
              sale.getCustomerId() != null ? customerNamesById.get(sale.getCustomerId()) : null;
          result.add(
              new RecentActivityItem(
                  ActivityEventType.SALE_RECORDED,
                  sale.getId(),
                  sale.getCreatedAt(),
                  sale.getId(),
                  sale.getSaleReference(),
                  sale.getTotalAmount(),
                  sale.getInitialPaidAmount(),
                  null,
                  null,
                  sale.getCustomerId(),
                  customerName,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null));
        }
        case LATER_PAYMENT -> {
          SalePaymentEntity payment = c.payment();
          String customerName =
              payment.getCustomerId() != null
                  ? customerNamesById.get(payment.getCustomerId())
                  : null;
          result.add(
              new RecentActivityItem(
                  ActivityEventType.LATER_PAYMENT,
                  payment.getId(),
                  payment.getPaidAt(),
                  payment.getSaleId(),
                  saleReferencesById.get(payment.getSaleId()),
                  null,
                  null,
                  payment.getId(),
                  payment.getAmount(),
                  payment.getCustomerId(),
                  customerName,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null));
        }
        case STOCK_ADJUSTMENT -> {
          StockMovementEntity movement = c.adjustment();
          ProductEntity product = productsById.get(movement.getProductId());
          result.add(
              new RecentActivityItem(
                  ActivityEventType.STOCK_ADJUSTMENT,
                  movement.getId(),
                  movement.getCreatedAt(),
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  movement.getProductId(),
                  product != null ? product.getName() : null,
                  product != null ? product.getSku() : null,
                  movement.getQuantityDelta(),
                  movement.getBalanceBefore(),
                  movement.getBalanceAfter(),
                  movement.getReason()));
        }
      }
    }
    return result;
  }
}
