package com.bizpilot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bizpilot.common.BusinessDateUtils;
import com.bizpilot.customers.CustomerDtos.CreateCustomerRequest;
import com.bizpilot.customers.CustomerDtos.CustomerSummaryResponse;
import com.bizpilot.customers.CustomerService;
import com.bizpilot.inventory.InventoryDtos.AdjustStockRequest;
import com.bizpilot.inventory.InventoryDtos.CreateProductRequest;
import com.bizpilot.inventory.InventoryDtos.ProductResponse;
import com.bizpilot.inventory.InventoryDtos.ProductStatus;
import com.bizpilot.inventory.InventoryService;
import com.bizpilot.overview.OverviewDtos.ActivityEventType;
import com.bizpilot.overview.OverviewDtos.RecentActivityItem;
import com.bizpilot.overview.OverviewDtos.WorkspaceOverviewResponse;
import com.bizpilot.overview.OverviewService;
import com.bizpilot.sales.SaleDtos.ConfirmSaleLineRequest;
import com.bizpilot.sales.SaleDtos.ConfirmSaleRequest;
import com.bizpilot.sales.SaleDtos.RecordPaymentRequest;
import com.bizpilot.sales.SaleDtos.SaleReceiptResponse;
import com.bizpilot.sales.SaleService;
import com.bizpilot.user.UserEntity;
import com.bizpilot.user.UserRepository;
import com.bizpilot.workspace.WorkspaceAccessDeniedException;
import com.bizpilot.workspace.WorkspaceDtos.CreateWorkspaceRequest;
import com.bizpilot.workspace.WorkspaceDtos.WorkspaceDetailResponse;
import com.bizpilot.workspace.WorkspaceService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
class OverviewIntegrationTest {

  static final class MutableClock extends Clock {
    private final AtomicReference<Instant> current =
        new AtomicReference<>(Instant.parse("2026-12-10T05:00:00Z"));
    private final ZoneId zone;

    MutableClock(ZoneId zone) {
      this.zone = zone;
    }

    void setIstDateTime(int year, int month, int day, int hour, int minute) {
      Instant instant =
          LocalDate.of(year, month, day)
              .atTime(hour, minute)
              .atZone(BusinessDateUtils.BUSINESS_ZONE)
              .toInstant();
      current.set(instant);
    }

    @Override
    public ZoneId getZone() {
      return zone;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return current.get();
    }
  }

  @TestConfiguration
  static class FixedClockConfig {
    @Bean
    @Primary
    MutableClock testMutableClock() {
      return new MutableClock(BusinessDateUtils.BUSINESS_ZONE);
    }
  }

  @Autowired private MutableClock testClock;
  @Autowired private UserRepository userRepository;
  @Autowired private WorkspaceService workspaceService;
  @Autowired private InventoryService inventoryService;
  @Autowired private CustomerService customerService;
  @Autowired private SaleService saleService;
  @Autowired private OverviewService overviewService;
  @Autowired private JdbcTemplate jdbcTemplate;

  private final List<UUID> createdUserIds = new ArrayList<>();

  @AfterEach
  void cleanup() {
    userRepository.deleteAllById(createdUserIds);
    createdUserIds.clear();
  }

  private record OwnerWorkspace(UUID ownerId, WorkspaceDetailResponse workspace) {}

  private OwnerWorkspace createOwnerAndWorkspace(String businessName) {
    UUID userId = UUID.randomUUID();
    UserEntity user =
        userRepository.saveAndFlush(
            new UserEntity(
                userId,
                "Overview Owner",
                "overview-" + userId + "@bizpilot.local",
                "$2a$12$dummyhash"));
    createdUserIds.add(user.getId());
    WorkspaceDetailResponse ws =
        workspaceService.createWorkspace(user.getId(), new CreateWorkspaceRequest(businessName));
    return new OwnerWorkspace(user.getId(), ws);
  }

  @Test
  void twoBusinessDaysVerifySalesCollectionsOverdueRolloverAndReceiptAgreement() {
    // Day 1: 2026-12-10 10:30 IST
    testClock.setIstDateTime(2026, 12, 10, 10, 30);

    OwnerWorkspace ow = createOwnerAndWorkspace("Day Rollover Store");
    UUID wsId = ow.workspace().id();
    UUID ownerId = ow.ownerId();

    ProductResponse notebooks =
        inventoryService.createProduct(
            wsId,
            ownerId,
            new CreateProductRequest("A5 notebook", "NB-A5", new BigDecimal("200.00"), 12, 10));
    CustomerSummaryResponse meera =
        customerService.createCustomer(
            wsId, ownerId, new CreateCustomerRequest("Meera Shah", "9876543210"));

    LocalDate day1 = LocalDate.of(2026, 12, 10);
    SaleReceiptResponse sale =
        saleService.confirmPaidSale(
            wsId,
            ownerId,
            new ConfirmSaleRequest(
                "day1-sale-" + UUID.randomUUID(),
                List.of(new ConfirmSaleLineRequest(notebooks.id(), 3, new BigDecimal("200.00"))),
                meera.id(),
                new BigDecimal("400.00"),
                day1));

    WorkspaceOverviewResponse day1Overview = overviewService.getWorkspaceOverview(wsId, ownerId);
    assertThat(day1Overview.businessDate()).isEqualTo(day1);
    assertThat(day1Overview.salesTodayAmount()).isEqualByComparingTo("600.00");
    assertThat(day1Overview.salesTodayCount()).isEqualTo(1L);
    assertThat(day1Overview.paymentsReceivedToday()).isEqualByComparingTo("400.00");
    assertThat(day1Overview.outstandingNow()).isEqualByComparingTo("200.00");
    assertThat(day1Overview.overdueNow()).isEqualByComparingTo("0.00");
    assertThat(day1Overview.totalNeedsAttentionProducts()).isEqualTo(1L);
    assertThat(day1Overview.needsAttentionProducts()).hasSize(1);
    assertThat(day1Overview.needsAttentionProducts().getFirst().name()).isEqualTo("A5 notebook");
    assertThat(day1Overview.needsAttentionProducts().getFirst().stockOnHand()).isEqualTo(9);
    assertThat(day1Overview.needsAttentionProducts().getFirst().lowStockThreshold()).isEqualTo(10);
    assertThat(day1Overview.needsAttentionProducts().getFirst().status())
        .isEqualTo(ProductStatus.LOW_STOCK);
    assertThat(day1Overview.overdueReceipts()).isEmpty();

    // Advance to Day 2 before any payment: 2026-12-11 09:15 IST
    testClock.setIstDateTime(2026, 12, 11, 9, 15);
    LocalDate day2 = LocalDate.of(2026, 12, 11);

    WorkspaceOverviewResponse day2BeforePay = overviewService.getWorkspaceOverview(wsId, ownerId);
    assertThat(day2BeforePay.businessDate()).isEqualTo(day2);
    assertThat(day2BeforePay.salesTodayAmount()).isEqualByComparingTo("0.00");
    assertThat(day2BeforePay.salesTodayCount()).isEqualTo(0L);
    assertThat(day2BeforePay.paymentsReceivedToday()).isEqualByComparingTo("0.00");
    assertThat(day2BeforePay.outstandingNow()).isEqualByComparingTo("200.00");
    assertThat(day2BeforePay.overdueNow()).isEqualByComparingTo("200.00");
    assertThat(day2BeforePay.totalOverdueReceipts()).isEqualTo(1L);
    assertThat(day2BeforePay.overdueReceipts()).hasSize(1);
    assertThat(day2BeforePay.overdueReceipts().getFirst().saleId()).isEqualTo(sale.id());
    assertThat(day2BeforePay.overdueReceipts().getFirst().balanceDue())
        .isEqualByComparingTo("200.00");

    // Collect ₹80 on Day 2 against the Day 1 receipt
    saleService.recordReceiptPayment(
        wsId,
        sale.id(),
        ownerId,
        new RecordPaymentRequest("day2-pay-" + UUID.randomUUID(), new BigDecimal("80.00")));

    WorkspaceOverviewResponse day2AfterPay = overviewService.getWorkspaceOverview(wsId, ownerId);
    assertThat(day2AfterPay.salesTodayAmount()).isEqualByComparingTo("0.00");
    assertThat(day2AfterPay.salesTodayCount()).isEqualTo(0L);
    assertThat(day2AfterPay.paymentsReceivedToday()).isEqualByComparingTo("80.00");
    assertThat(day2AfterPay.outstandingNow()).isEqualByComparingTo("120.00");
    assertThat(day2AfterPay.overdueNow()).isEqualByComparingTo("120.00");
    assertThat(day2AfterPay.overdueReceipts()).hasSize(1);
    assertThat(day2AfterPay.overdueReceipts().getFirst().balanceDue())
        .isEqualByComparingTo("120.00");

    // Follow dashboard link to the receipt and verify amounts agree
    SaleReceiptResponse linkedReceipt =
        saleService.getSaleReceipt(
            wsId, day2AfterPay.overdueReceipts().getFirst().saleId(), ownerId);
    assertThat(linkedReceipt.totalAmount()).isEqualByComparingTo("600.00");
    assertThat(linkedReceipt.initialPaidAmount()).isEqualByComparingTo("400.00");
    assertThat(linkedReceipt.amountPaid()).isEqualByComparingTo("480.00");
    assertThat(linkedReceipt.balanceDue()).isEqualByComparingTo("120.00");
    assertThat(linkedReceipt.overdue()).isTrue();
    assertThat(linkedReceipt.laterPayments()).hasSize(1);
    assertThat(linkedReceipt.laterPayments().getFirst().amount()).isEqualByComparingTo("80.00");
  }

  @Test
  void emptyWorkspaceAndIsolationBetweenTwoWorkspaces() {
    testClock.setIstDateTime(2026, 12, 10, 12, 0);

    OwnerWorkspace owA = createOwnerAndWorkspace("Empty Store A");
    OwnerWorkspace owB = createOwnerAndWorkspace("Active Store B");

    WorkspaceOverviewResponse emptyOverview =
        overviewService.getWorkspaceOverview(owA.workspace().id(), owA.ownerId());
    assertThat(emptyOverview.businessDate()).isEqualTo(LocalDate.of(2026, 12, 10));
    assertThat(emptyOverview.totalProducts()).isZero();
    assertThat(emptyOverview.salesTodayAmount()).isEqualByComparingTo("0.00");
    assertThat(emptyOverview.salesTodayCount()).isZero();
    assertThat(emptyOverview.paymentsReceivedToday()).isEqualByComparingTo("0.00");
    assertThat(emptyOverview.outstandingNow()).isEqualByComparingTo("0.00");
    assertThat(emptyOverview.overdueNow()).isEqualByComparingTo("0.00");
    assertThat(emptyOverview.needsAttentionProducts()).isEmpty();
    assertThat(emptyOverview.overdueReceipts()).isEmpty();

    // Populate Store B and confirm Store A stays zeroed and Owner A cannot read Store B
    ProductResponse itemB =
        inventoryService.createProduct(
            owB.workspace().id(),
            owB.ownerId(),
            new CreateProductRequest("Pen", "PEN-B", new BigDecimal("50.00"), 5, 5));
    CustomerSummaryResponse custB =
        customerService.createCustomer(
            owB.workspace().id(), owB.ownerId(), new CreateCustomerRequest("Buyer B", null));
    saleService.confirmPaidSale(
        owB.workspace().id(),
        owB.ownerId(),
        new ConfirmSaleRequest(
            "b-sale-" + UUID.randomUUID(),
            List.of(new ConfirmSaleLineRequest(itemB.id(), 2, new BigDecimal("50.00"))),
            custB.id(),
            new BigDecimal("20.00"),
            LocalDate.of(2026, 12, 9)));

    WorkspaceOverviewResponse storeAAfterStoreB =
        overviewService.getWorkspaceOverview(owA.workspace().id(), owA.ownerId());
    assertThat(storeAAfterStoreB.totalProducts()).isZero();
    assertThat(storeAAfterStoreB.salesTodayAmount()).isEqualByComparingTo("0.00");
    assertThat(storeAAfterStoreB.outstandingNow()).isEqualByComparingTo("0.00");

    assertThatThrownBy(
            () -> overviewService.getWorkspaceOverview(owB.workspace().id(), owA.ownerId()))
        .isInstanceOf(WorkspaceAccessDeniedException.class);
  }

  @Test
  void multiLineSaleWithMultiplePaymentsDoesNotDoubleCountAndTruncatesSortedLists() {
    testClock.setIstDateTime(2026, 12, 10, 14, 0);

    OwnerWorkspace ow = createOwnerAndWorkspace("Multi Line & Truncation Store");
    UUID wsId = ow.workspace().id();
    UUID ownerId = ow.ownerId();

    ProductResponse p1 =
        inventoryService.createProduct(
            wsId, ownerId, new CreateProductRequest("Item 1", "IT-1", new BigDecimal("100.00"), 10, 5));
    ProductResponse p2 =
        inventoryService.createProduct(
            wsId, ownerId, new CreateProductRequest("Item 2", "IT-2", new BigDecimal("50.00"), 10, 5));
    ProductResponse p3 =
        inventoryService.createProduct(
            wsId, ownerId, new CreateProductRequest("Item 3", "IT-3", new BigDecimal("25.00"), 20, 5));

    CustomerSummaryResponse customer =
        customerService.createCustomer(wsId, ownerId, new CreateCustomerRequest("Bulk Buyer", null));

    // Single sale with 3 lines (2*100 + 1*50 + 3*25 = 325.00), ₹100 at sale + ₹50 + ₹75 later today
    SaleReceiptResponse multiLineSale =
        saleService.confirmPaidSale(
            wsId,
            ownerId,
            new ConfirmSaleRequest(
                "multi-" + UUID.randomUUID(),
                List.of(
                    new ConfirmSaleLineRequest(p1.id(), 2, new BigDecimal("100.00")),
                    new ConfirmSaleLineRequest(p2.id(), 1, new BigDecimal("50.00")),
                    new ConfirmSaleLineRequest(p3.id(), 3, new BigDecimal("25.00"))),
                customer.id(),
                new BigDecimal("100.00"),
                LocalDate.of(2026, 12, 12)));
    saleService.recordReceiptPayment(
        wsId,
        multiLineSale.id(),
        ownerId,
        new RecordPaymentRequest("multi-pay-1-" + UUID.randomUUID(), new BigDecimal("50.00")));
    saleService.recordReceiptPayment(
        wsId,
        multiLineSale.id(),
        ownerId,
        new RecordPaymentRequest("multi-pay-2-" + UUID.randomUUID(), new BigDecimal("75.00")));

    WorkspaceOverviewResponse afterMulti = overviewService.getWorkspaceOverview(wsId, ownerId);
    assertThat(afterMulti.salesTodayAmount()).isEqualByComparingTo("325.00");
    assertThat(afterMulti.salesTodayCount()).isEqualTo(1L);
    assertThat(afterMulti.paymentsReceivedToday()).isEqualByComparingTo("225.00");
    assertThat(afterMulti.outstandingNow()).isEqualByComparingTo("100.00");
    assertThat(afterMulti.overdueNow()).isEqualByComparingTo("0.00");

    // Add 7 low/out-of-stock products (2 out-of-stock, 5 low-stock) and 6 overdue receipts
    ProductResponse oosA =
        inventoryService.createProduct(
            wsId, ownerId, new CreateProductRequest("Out A", "OOS-A", new BigDecimal("10.00"), 0, 4));
    ProductResponse lowB =
        inventoryService.createProduct(
            wsId, ownerId, new CreateProductRequest("Low B", "LOW-B", new BigDecimal("10.00"), 2, 5));
    inventoryService.createProduct(
        wsId, ownerId, new CreateProductRequest("Out B", "OOS-B", new BigDecimal("10.00"), 0, 4));
    for (int i = 1; i <= 4; i++) {
      inventoryService.createProduct(
          wsId,
          ownerId,
          new CreateProductRequest("Low Extra " + i, "LE-" + i, new BigDecimal("10.00"), 3, 5));
    }
    assertThat(oosA.status()).isEqualTo(ProductStatus.OUT_OF_STOCK);
    assertThat(lowB.status()).isEqualTo(ProductStatus.LOW_STOCK);

    // 6 overdue receipts due Dec 1 .. Dec 6 while business date is Dec 10
    for (int day = 6; day >= 1; day--) {
      saleService.confirmPaidSale(
          wsId,
          ownerId,
          new ConfirmSaleRequest(
              "overdue-" + day + "-" + UUID.randomUUID(),
              List.of(new ConfirmSaleLineRequest(p3.id(), 1, new BigDecimal("25.00"))),
              customer.id(),
              BigDecimal.ZERO,
              LocalDate.of(2026, 12, day)));
    }

    WorkspaceOverviewResponse truncated = overviewService.getWorkspaceOverview(wsId, ownerId);
    assertThat(truncated.totalNeedsAttentionProducts()).isEqualTo(7L);
    assertThat(truncated.needsAttentionProducts()).hasSize(5);
    // Out-of-stock items come first
    assertThat(truncated.needsAttentionProducts().get(0).status())
        .isEqualTo(ProductStatus.OUT_OF_STOCK);
    assertThat(truncated.needsAttentionProducts().get(1).status())
        .isEqualTo(ProductStatus.OUT_OF_STOCK);

    assertThat(truncated.totalOverdueReceipts()).isEqualTo(6L);
    assertThat(truncated.overdueReceipts()).hasSize(5);
    // Oldest due dates first: Dec 1, Dec 2, Dec 3, Dec 4, Dec 5
    assertThat(truncated.overdueReceipts().get(0).dueDate()).isEqualTo(LocalDate.of(2026, 12, 1));
    assertThat(truncated.overdueReceipts().get(1).dueDate()).isEqualTo(LocalDate.of(2026, 12, 2));
    assertThat(truncated.overdueReceipts().get(4).dueDate()).isEqualTo(LocalDate.of(2026, 12, 5));
  }

  @Test
  void recentActivityShowsThreeDistinctEventsNewestFirstAndPreservesCheckoutAmount()
      throws InterruptedException {
    OwnerWorkspace ow = createOwnerAndWorkspace("Recent Activity Store");
    UUID wsId = ow.workspace().id();
    UUID ownerId = ow.ownerId();

    assertThat(overviewService.getWorkspaceOverview(wsId, ownerId).recentActivity()).isEmpty();

    ProductResponse notebook =
        inventoryService.createProduct(
            wsId,
            ownerId,
            new CreateProductRequest("A5 notebook", "NB-A5", new BigDecimal("200.00"), 12, 5));
    ProductResponse pen =
        inventoryService.createProduct(
            wsId,
            ownerId,
            new CreateProductRequest("Ball pen", "PEN-01", new BigDecimal("100.00"), 20, 5));
    CustomerSummaryResponse customer =
        customerService.createCustomer(
            wsId, ownerId, new CreateCustomerRequest("Rohan Traders", "9811100001"));

    // 1. Multi-product credit sale of ₹600 with ₹400 received at checkout (appears as 1 event)
    SaleReceiptResponse sale =
        saleService.confirmPaidSale(
            wsId,
            ownerId,
            new ConfirmSaleRequest(
                "ra-sale-" + UUID.randomUUID(),
                List.of(
                    new ConfirmSaleLineRequest(notebook.id(), 2, new BigDecimal("200.00")),
                    new ConfirmSaleLineRequest(pen.id(), 2, new BigDecimal("100.00"))),
                customer.id(),
                new BigDecimal("400.00"),
                LocalDate.of(2026, 12, 15)));

    // 2. Collect ₹80 later against that receipt (balance becomes ₹120)
    saleService.recordReceiptPayment(
        wsId,
        sale.id(),
        ownerId,
        new RecordPaymentRequest("ra-pay-" + UUID.randomUUID(), new BigDecimal("80.00")));

    // 3. Adjust notebook stock by +2 ("Shelf recount") -> 10 to 12
    inventoryService.adjustStock(
        wsId, notebook.id(), ownerId, new AdjustStockRequest(2, "Shelf recount"));

    // Ensure distinct, deterministic chronological timestamps (sale < later payment < adjustment)
    jdbcTemplate.update(
        "UPDATE sales SET created_at = TIMESTAMP WITH TIME ZONE '2026-12-07 09:00:00+00' WHERE id = ?",
        sale.id());
    jdbcTemplate.update(
        "UPDATE sale_payments SET paid_at = TIMESTAMP WITH TIME ZONE '2026-12-07 09:05:00+00' WHERE sale_id = ? AND payment_type = 'LATER_PAYMENT'",
        sale.id());
    jdbcTemplate.update(
        "UPDATE stock_movements SET created_at = TIMESTAMP WITH TIME ZONE '2026-12-07 09:10:00+00' WHERE workspace_id = ? AND movement_type = 'ADJUSTMENT'",
        wsId);

    WorkspaceOverviewResponse overview = overviewService.getWorkspaceOverview(wsId, ownerId);
    List<RecentActivityItem> activity = overview.recentActivity();
    assertThat(activity).hasSize(3);

    RecentActivityItem first = activity.get(0);
    assertThat(first.eventType()).isEqualTo(ActivityEventType.STOCK_ADJUSTMENT);
    assertThat(first.productId()).isEqualTo(notebook.id());
    assertThat(first.productName()).isEqualTo("A5 notebook");
    assertThat(first.productSku()).isEqualTo("NB-A5");
    assertThat(first.quantityDelta()).isEqualTo(2);
    assertThat(first.balanceBefore()).isEqualTo(10);
    assertThat(first.balanceAfter()).isEqualTo(12);
    assertThat(first.adjustmentReason()).isEqualTo("Shelf recount");

    RecentActivityItem second = activity.get(1);
    assertThat(second.eventType()).isEqualTo(ActivityEventType.LATER_PAYMENT);
    assertThat(second.paymentAmount()).isEqualByComparingTo("80.00");
    assertThat(second.customerName()).isEqualTo("Rohan Traders");
    assertThat(second.saleId()).isEqualTo(sale.id());
    assertThat(second.saleReference()).isEqualTo(sale.saleReference());

    RecentActivityItem third = activity.get(2);
    assertThat(third.eventType()).isEqualTo(ActivityEventType.SALE_RECORDED);
    assertThat(third.saleId()).isEqualTo(sale.id());
    assertThat(third.saleReference()).isEqualTo(sale.saleReference());
    assertThat(third.saleTotal()).isEqualByComparingTo("600.00");
    assertThat(third.amountReceivedAtCheckout()).isEqualByComparingTo("400.00");

    assertThat(saleService.getSaleReceipt(wsId, sale.id(), ownerId).balanceDue())
        .isEqualByComparingTo("120.00");
  }

  @Test
  void recentActivityCombinedTenLimitEqualTimestampsAndWorkspaceIsolation() {
    OwnerWorkspace wsA = createOwnerAndWorkspace("Store Alpha");
    OwnerWorkspace wsB = createOwnerAndWorkspace("Store Beta");

    ProductResponse prodA =
        inventoryService.createProduct(
            wsA.workspace().id(),
            wsA.ownerId(),
            new CreateProductRequest("Prod A", "SKU-A", new BigDecimal("100.00"), 100, 5));
    CustomerSummaryResponse custA =
        customerService.createCustomer(
            wsA.workspace().id(), wsA.ownerId(), new CreateCustomerRequest("Cust A", null));

    ProductResponse prodB =
        inventoryService.createProduct(
            wsB.workspace().id(),
            wsB.ownerId(),
            new CreateProductRequest("Prod B", "SKU-B", new BigDecimal("50.00"), 50, 5));

    // Create 14 events in Workspace A (6 sales, 4 later payments, 4 adjustments)
    List<SaleReceiptResponse> salesA = new ArrayList<>();
    for (int i = 0; i < 6; i++) {
      salesA.add(
          saleService.confirmPaidSale(
              wsA.workspace().id(),
              wsA.ownerId(),
              new ConfirmSaleRequest(
                  "a-sale-" + i + "-" + UUID.randomUUID(),
                  List.of(new ConfirmSaleLineRequest(prodA.id(), 1, new BigDecimal("100.00"))),
                  custA.id(),
                  new BigDecimal("20.00"),
                  LocalDate.of(2026, 12, 20))));
    }
    for (int i = 0; i < 4; i++) {
      saleService.recordReceiptPayment(
          wsA.workspace().id(),
          salesA.get(i).id(),
          wsA.ownerId(),
          new RecordPaymentRequest("a-pay-" + i + "-" + UUID.randomUUID(), new BigDecimal("10.00")));
    }
    for (int i = 0; i < 4; i++) {
      inventoryService.adjustStock(
          wsA.workspace().id(), prodA.id(), wsA.ownerId(), new AdjustStockRequest(1, "Recount " + i));
    }

    // Force equal timestamps across all Workspace A events to verify stable tie-breaking
    jdbcTemplate.update(
        "UPDATE sales SET created_at = TIMESTAMP WITH TIME ZONE '2026-12-07 10:00:00+00' WHERE workspace_id = ?",
        wsA.workspace().id());
    jdbcTemplate.update(
        "UPDATE sale_payments SET paid_at = TIMESTAMP WITH TIME ZONE '2026-12-07 10:00:00+00' WHERE workspace_id = ?",
        wsA.workspace().id());
    jdbcTemplate.update(
        "UPDATE stock_movements SET created_at = TIMESTAMP WITH TIME ZONE '2026-12-07 10:00:00+00' WHERE workspace_id = ?",
        wsA.workspace().id());

    // Create 2 events in Workspace B
    saleService.confirmPaidSale(
        wsB.workspace().id(),
        wsB.ownerId(),
        new ConfirmSaleRequest(
            "b-sale-" + UUID.randomUUID(),
            List.of(new ConfirmSaleLineRequest(prodB.id(), 1, new BigDecimal("50.00")))));
    inventoryService.adjustStock(
        wsB.workspace().id(), prodB.id(), wsB.ownerId(), new AdjustStockRequest(3, "Beta count"));

    List<RecentActivityItem> firstReadA =
        overviewService.getWorkspaceOverview(wsA.workspace().id(), wsA.ownerId()).recentActivity();
    List<RecentActivityItem> secondReadA =
        overviewService.getWorkspaceOverview(wsA.workspace().id(), wsA.ownerId()).recentActivity();
    assertThat(firstReadA).hasSize(10);
    assertThat(firstReadA)
        .extracting(RecentActivityItem::eventId)
        .containsExactlyElementsOf(secondReadA.stream().map(RecentActivityItem::eventId).toList());
    assertThat(firstReadA)
        .noneMatch(item -> "SKU-B".equals(item.productSku()) || "Beta count".equals(item.adjustmentReason()));

    List<RecentActivityItem> activityB =
        overviewService.getWorkspaceOverview(wsB.workspace().id(), wsB.ownerId()).recentActivity();
    assertThat(activityB).hasSize(2);
  }
}
