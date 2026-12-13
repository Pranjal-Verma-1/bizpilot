package com.bizpilot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bizpilot.common.BusinessDateUtils;
import com.bizpilot.customers.CustomerDtos.CreateCustomerRequest;
import com.bizpilot.customers.CustomerDtos.CustomerDetailResponse;
import com.bizpilot.customers.CustomerDtos.CustomerSummaryResponse;
import com.bizpilot.customers.CustomerDtos.UpdateCustomerRequest;
import com.bizpilot.customers.CustomerNotFoundException;
import com.bizpilot.customers.CustomerService;
import com.bizpilot.inventory.InventoryDtos.CreateProductRequest;
import com.bizpilot.inventory.InventoryDtos.ProductResponse;
import com.bizpilot.inventory.InventoryDtos.StockMovementResponse;
import com.bizpilot.inventory.InventoryService;
import com.bizpilot.inventory.StockMovementEntity;
import com.bizpilot.sales.CustomerRequiredForCreditException;
import com.bizpilot.sales.DuplicateRequestIdConflictException;
import com.bizpilot.sales.InvalidSalePaymentException;
import com.bizpilot.sales.ReceiptPaymentConflictException;
import com.bizpilot.sales.SaleDtos.ConfirmSaleLineRequest;
import com.bizpilot.sales.SaleDtos.ConfirmSaleRequest;
import com.bizpilot.sales.SaleDtos.RecordPaymentRequest;
import com.bizpilot.sales.SaleDtos.SaleReceiptResponse;
import com.bizpilot.sales.SaleNotFoundException;
import com.bizpilot.sales.SaleService;
import com.bizpilot.user.UserEntity;
import com.bizpilot.user.UserRepository;
import com.bizpilot.workspace.WorkspaceAccessDeniedException;
import com.bizpilot.workspace.WorkspaceDtos.CreateWorkspaceRequest;
import com.bizpilot.workspace.WorkspaceDtos.WorkspaceDetailResponse;
import com.bizpilot.workspace.WorkspaceService;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class CreditSalesIntegrationTest {

  @Autowired private UserRepository userRepository;
  @Autowired private WorkspaceService workspaceService;
  @Autowired private InventoryService inventoryService;
  @Autowired private CustomerService customerService;
  @Autowired private SaleService saleService;
  @Autowired private DataSource dataSource;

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
                "Shop Owner",
                "credit-" + userId + "@bizpilot.local",
                "$2a$12$dummyhash"));
    createdUserIds.add(user.getId());
    WorkspaceDetailResponse ws =
        workspaceService.createWorkspace(user.getId(), new CreateWorkspaceRequest(businessName));
    return new OwnerWorkspace(user.getId(), ws);
  }

  @Test
  void preV4ReceiptRemainsFullyPaidWithZeroBalanceAfterV4Migration() throws Exception {
    String schema = "v3_upgrade_" + UUID.randomUUID().toString().replace("-", "");
    try (Connection conn = dataSource.getConnection();
        Statement stmt = conn.createStatement()) {
      stmt.execute("CREATE SCHEMA " + schema);
    }

    try {
      Flyway.configure()
          .dataSource(dataSource)
          .schemas(schema)
          .locations("classpath:db/migration")
          .target("3")
          .load()
          .migrate();

      UUID userId = UUID.randomUUID();
      UUID workspaceId = UUID.randomUUID();
      UUID productId = UUID.randomUUID();
      UUID saleId = UUID.randomUUID();

      try (Connection conn = dataSource.getConnection();
          Statement stmt = conn.createStatement()) {
        stmt.execute("SET search_path TO " + schema);
        try (PreparedStatement ps =
            conn.prepareStatement(
                "INSERT INTO users (id, full_name, email, password_hash) VALUES (?, ?, ?, ?)")) {
          ps.setObject(1, userId);
          ps.setString(2, "Legacy Owner");
          ps.setString(3, "legacy-" + userId + "@bizpilot.local");
          ps.setString(4, "$2a$12$dummyhash");
          ps.executeUpdate();
        }
        try (PreparedStatement ps =
            conn.prepareStatement(
                "INSERT INTO workspaces (id, owner_id, business_name) VALUES (?, ?, ?)")) {
          ps.setObject(1, workspaceId);
          ps.setObject(2, userId);
          ps.setString(3, "V3 Legacy Store");
          ps.executeUpdate();
        }
        try (PreparedStatement ps =
            conn.prepareStatement(
                "INSERT INTO products (id, workspace_id, name, sku, selling_price, stock_on_hand, low_stock_threshold) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?)")) {
          ps.setObject(1, productId);
          ps.setObject(2, workspaceId);
          ps.setString(3, "A5 notebook");
          ps.setString(4, "NB-A5");
          ps.setBigDecimal(5, new BigDecimal("200.00"));
          ps.setInt(6, 9);
          ps.setInt(7, 5);
          ps.executeUpdate();
        }
        try (PreparedStatement ps =
            conn.prepareStatement(
                "INSERT INTO sales (id, workspace_id, request_id, sale_reference, total_amount, amount_paid) "
                    + "VALUES (?, ?, ?, ?, ?, ?)")) {
          ps.setObject(1, saleId);
          ps.setObject(2, workspaceId);
          ps.setString(3, "legacy-req-1");
          ps.setString(4, "SALE-1001");
          ps.setBigDecimal(5, new BigDecimal("600.00"));
          ps.setBigDecimal(6, new BigDecimal("600.00"));
          ps.executeUpdate();
        }
        try (PreparedStatement ps =
            conn.prepareStatement(
                "INSERT INTO sale_lines (id, workspace_id, sale_id, product_id, product_name, sku, unit_price, quantity, line_total, line_order) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
          ps.setObject(1, UUID.randomUUID());
          ps.setObject(2, workspaceId);
          ps.setObject(3, saleId);
          ps.setObject(4, productId);
          ps.setString(5, "A5 notebook");
          ps.setString(6, "NB-A5");
          ps.setBigDecimal(7, new BigDecimal("200.00"));
          ps.setInt(8, 3);
          ps.setBigDecimal(9, new BigDecimal("600.00"));
          ps.setInt(10, 0);
          ps.executeUpdate();
        }
      }

      // Now apply V4 on top of existing V3 data
      Flyway.configure()
          .dataSource(dataSource)
          .schemas(schema)
          .locations("classpath:db/migration")
          .load()
          .migrate();

      try (Connection conn = dataSource.getConnection();
          Statement stmt = conn.createStatement()) {
        stmt.execute("SET search_path TO " + schema);
        try (ResultSet rs =
            stmt.executeQuery(
                "SELECT total_amount, initial_paid_amount, amount_paid, balance_due, customer_id, due_date "
                    + "FROM sales WHERE id = '" + saleId + "'")) {
          assertThat(rs.next()).isTrue();
          assertThat(rs.getBigDecimal("total_amount")).isEqualByComparingTo("600.00");
          assertThat(rs.getBigDecimal("initial_paid_amount")).isEqualByComparingTo("600.00");
          assertThat(rs.getBigDecimal("amount_paid")).isEqualByComparingTo("600.00");
          assertThat(rs.getBigDecimal("balance_due")).isEqualByComparingTo("0.00");
          assertThat(rs.getObject("customer_id")).isNull();
          assertThat(rs.getObject("due_date")).isNull();
        }

        try (ResultSet rs =
            stmt.executeQuery(
                "SELECT payment_type, amount FROM sale_payments WHERE sale_id = '" + saleId + "'")) {
          assertThat(rs.next()).isTrue();
          assertThat(rs.getString("payment_type")).isEqualTo("AT_SALE");
          assertThat(rs.getBigDecimal("amount")).isEqualByComparingTo("600.00");
          assertThat(rs.next()).isFalse();
        }
      }
    } finally {
      try (Connection conn = dataSource.getConnection();
          Statement stmt = conn.createStatement()) {
        stmt.execute("SET search_path TO public");
        stmt.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
      }
    }
  }

  @Test
  void meeraShahCreditSaleAndIncrementalPaymentsPreserveSaleAndSingleStockMovement() {
    OwnerWorkspace ow = createOwnerAndWorkspace("Patel Stores Credit Test");
    UUID wsId = ow.workspace().id();
    UUID ownerId = ow.ownerId();

    CustomerSummaryResponse meera =
        customerService.createCustomer(
            wsId, ownerId, new CreateCustomerRequest("Meera Shah", "9876543210"));
    // Duplicate name allowed and distinguished by customer ID
    CustomerSummaryResponse secondMeera =
        customerService.createCustomer(wsId, ownerId, new CreateCustomerRequest("Meera Shah", null));
    assertThat(secondMeera.id()).isNotEqualTo(meera.id());

    CustomerSummaryResponse editedMeera =
        customerService.updateCustomer(
            wsId, meera.id(), ownerId, new UpdateCustomerRequest("Meera Shah", "9876500001"));
    assertThat(editedMeera.phone()).isEqualTo("9876500001");

    ProductResponse notebook =
        inventoryService.createProduct(
            wsId,
            ownerId,
            new CreateProductRequest("A5 notebook", "NB-A5", new BigDecimal("200.00"), 12, 10));

    LocalDate todayIst = BusinessDateUtils.today(Clock.system(BusinessDateUtils.BUSINESS_ZONE));
    LocalDate tomorrow = todayIst.plusDays(1);

    SaleReceiptResponse creditReceipt =
        saleService.confirmPaidSale(
            wsId,
            ownerId,
            new ConfirmSaleRequest(
                "meera-sale-" + UUID.randomUUID(),
                List.of(new ConfirmSaleLineRequest(notebook.id(), 3, new BigDecimal("200.00"))),
                meera.id(),
                new BigDecimal("400.00"),
                tomorrow));

    assertThat(creditReceipt.customerId()).isEqualTo(meera.id());
    assertThat(creditReceipt.customerName()).isEqualTo("Meera Shah");
    assertThat(creditReceipt.totalAmount()).isEqualByComparingTo("600.00");
    assertThat(creditReceipt.initialPaidAmount()).isEqualByComparingTo("400.00");
    assertThat(creditReceipt.amountPaid()).isEqualByComparingTo("400.00");
    assertThat(creditReceipt.balanceDue()).isEqualByComparingTo("200.00");
    assertThat(creditReceipt.dueDate()).isEqualTo(tomorrow);
    assertThat(creditReceipt.overdue()).isFalse();
    assertThat(creditReceipt.laterPayments()).isEmpty();

    ProductResponse afterSale =
        inventoryService.listProducts(wsId, ownerId, "NB-A5", false).products().getFirst();
    assertThat(afterSale.stockOnHand()).isEqualTo(9);

    CustomerDetailResponse detailAfterSale =
        customerService.getCustomerDetail(wsId, meera.id(), ownerId, todayIst);
    assertThat(detailAfterSale.totalOutstanding()).isEqualByComparingTo("200.00");
    assertThat(detailAfterSale.overdueAmount()).isEqualByComparingTo("0.00");
    assertThat(detailAfterSale.openReceipts()).hasSize(1);
    assertThat(detailAfterSale.openReceipts().getFirst().saleId()).isEqualTo(creditReceipt.id());

    // Duplicate-named customer remains unaffected (zero outstanding)
    CustomerDetailResponse otherMeera =
        customerService.getCustomerDetail(wsId, secondMeera.id(), ownerId, todayIst);
    assertThat(otherMeera.totalOutstanding()).isEqualByComparingTo("0.00");
    assertThat(otherMeera.openReceipts()).isEmpty();

    // Pay ₹80 against that receipt
    SaleReceiptResponse afterPay1 =
        saleService.recordReceiptPayment(
            wsId,
            creditReceipt.id(),
            ownerId,
            new RecordPaymentRequest("pay-80-" + UUID.randomUUID(), new BigDecimal("80.00")));
    assertThat(afterPay1.initialPaidAmount()).isEqualByComparingTo("400.00");
    assertThat(afterPay1.amountPaid()).isEqualByComparingTo("480.00");
    assertThat(afterPay1.balanceDue()).isEqualByComparingTo("120.00");
    assertThat(afterPay1.laterPayments()).hasSize(1);
    assertThat(afterPay1.laterPayments().getFirst().amount()).isEqualByComparingTo("80.00");

    CustomerDetailResponse detailAfterPay1 =
        customerService.getCustomerDetail(wsId, meera.id(), ownerId, todayIst);
    assertThat(detailAfterPay1.totalOutstanding()).isEqualByComparingTo("120.00");

    // Pay remaining ₹120 against that receipt
    SaleReceiptResponse afterPay2 =
        saleService.recordReceiptPayment(
            wsId,
            creditReceipt.id(),
            ownerId,
            new RecordPaymentRequest("pay-120-" + UUID.randomUUID(), new BigDecimal("120.00")));
    assertThat(afterPay2.initialPaidAmount()).isEqualByComparingTo("400.00");
    assertThat(afterPay2.amountPaid()).isEqualByComparingTo("600.00");
    assertThat(afterPay2.balanceDue()).isEqualByComparingTo("0.00");
    assertThat(afterPay2.laterPayments()).hasSize(2);
    assertThat(afterPay2.laterPayments().get(0).amount()).isEqualByComparingTo("80.00");
    assertThat(afterPay2.laterPayments().get(1).amount()).isEqualByComparingTo("120.00");

    // Reopen receipt and verify 1 sale, 0 balance, and 1 SALE stock movement (-3)
    SaleReceiptResponse reopened =
        saleService.getSaleReceipt(wsId, creditReceipt.id(), ownerId, todayIst);
    assertThat(reopened.balanceDue()).isEqualByComparingTo("0.00");
    assertThat(reopened.laterPayments()).hasSize(2);
    assertThat(saleService.listRecentSales(wsId, ownerId)).hasSize(1);

    List<StockMovementResponse> saleMovements =
        inventoryService.listMovements(wsId, notebook.id(), ownerId).stream()
            .filter(m -> StockMovementEntity.TYPE_SALE.equals(m.movementType()))
            .toList();
    assertThat(saleMovements).hasSize(1);
    assertThat(saleMovements.getFirst().quantityDelta()).isEqualTo(-3);
    assertThat(saleMovements.getFirst().balanceBefore()).isEqualTo(12);
    assertThat(saleMovements.getFirst().balanceAfter()).isEqualTo(9);
  }

  @Test
  void dueDateBoundaryVsFollowingDayAndUndatedBalance() {
    OwnerWorkspace ow = createOwnerAndWorkspace("Due Date Ledger Store");
    UUID wsId = ow.workspace().id();
    UUID ownerId = ow.ownerId();

    CustomerSummaryResponse customer =
        customerService.createCustomer(wsId, ownerId, new CreateCustomerRequest("Rohan Verma", null));
    ProductResponse item =
        inventoryService.createProduct(
            wsId,
            ownerId,
            new CreateProductRequest("Ledger Book", "LB-01", new BigDecimal("100.00"), 20, 5));

    LocalDate fixedDueDate = LocalDate.of(2026, 12, 15);
    LocalDate dayAfterDueDate = fixedDueDate.plusDays(1);

    // Sale 1: ₹200 due on 2026-12-15 (₹0 collected upfront)
    SaleReceiptResponse datedReceipt =
        saleService.confirmPaidSale(
            wsId,
            ownerId,
            new ConfirmSaleRequest(
                "dated-" + UUID.randomUUID(),
                List.of(new ConfirmSaleLineRequest(item.id(), 2, new BigDecimal("100.00"))),
                customer.id(),
                BigDecimal.ZERO,
                fixedDueDate));

    // Sale 2: ₹100 undated (₹0 collected upfront)
    SaleReceiptResponse undatedReceipt =
        saleService.confirmPaidSale(
            wsId,
            ownerId,
            new ConfirmSaleRequest(
                "undated-" + UUID.randomUUID(),
                List.of(new ConfirmSaleLineRequest(item.id(), 1, new BigDecimal("100.00"))),
                customer.id(),
                BigDecimal.ZERO,
                null));

    // On due date itself (2026-12-15): balance is outstanding, ₹0 overdue
    CustomerDetailResponse onDueDate =
        customerService.getCustomerDetail(wsId, customer.id(), ownerId, fixedDueDate);
    assertThat(onDueDate.totalOutstanding()).isEqualByComparingTo("300.00");
    assertThat(onDueDate.overdueAmount()).isEqualByComparingTo("0.00");
    assertThat(onDueDate.openReceipts()).hasSize(2);
    assertThat(onDueDate.openReceipts()).allMatch(r -> !r.overdue());

    // On following day (2026-12-16): dated balance becomes overdue; undated stays outstanding only
    CustomerDetailResponse dayAfter =
        customerService.getCustomerDetail(wsId, customer.id(), ownerId, dayAfterDueDate);
    assertThat(dayAfter.totalOutstanding()).isEqualByComparingTo("300.00");
    assertThat(dayAfter.overdueAmount()).isEqualByComparingTo("200.00");
    assertThat(
            dayAfter.openReceipts().stream()
                .filter(r -> r.saleId().equals(datedReceipt.id()))
                .findFirst()
                .orElseThrow()
                .overdue())
        .isTrue();
    assertThat(
            dayAfter.openReceipts().stream()
                .filter(r -> r.saleId().equals(undatedReceipt.id()))
                .findFirst()
                .orElseThrow()
                .overdue())
        .isFalse();

    // Verify Asia/Kolkata zone resolution at UTC boundary (19:00 UTC = 00:30 IST next day)
    Clock istNextDayClock =
        Clock.fixed(Instant.parse("2026-12-15T19:00:00Z"), BusinessDateUtils.BUSINESS_ZONE);
    assertThat(BusinessDateUtils.today(istNextDayClock)).isEqualTo(LocalDate.of(2026, 12, 16));
  }

  @Test
  void paymentIdempotencyRequestIdMismatchAndWalkInPaidCheckout() {
    OwnerWorkspace ow = createOwnerAndWorkspace("Idempotency Store");
    UUID wsId = ow.workspace().id();
    UUID ownerId = ow.ownerId();

    CustomerSummaryResponse customer =
        customerService.createCustomer(wsId, ownerId, new CreateCustomerRequest("Neha Gupta", null));
    ProductResponse item =
        inventoryService.createProduct(
            wsId,
            ownerId,
            new CreateProductRequest("Pen Pack", "PP-10", new BigDecimal("100.00"), 15, 3));

    // Walk-in fully paid checkout requires no customer and leaves 0 balance
    SaleReceiptResponse walkInPaid =
        saleService.confirmPaidSale(
            wsId,
            ownerId,
            new ConfirmSaleRequest(
                "walkin-" + UUID.randomUUID(),
                List.of(new ConfirmSaleLineRequest(item.id(), 2, new BigDecimal("100.00")))));
    assertThat(walkInPaid.customerId()).isNull();
    assertThat(walkInPaid.totalAmount()).isEqualByComparingTo("200.00");
    assertThat(walkInPaid.initialPaidAmount()).isEqualByComparingTo("200.00");
    assertThat(walkInPaid.amountPaid()).isEqualByComparingTo("200.00");
    assertThat(walkInPaid.balanceDue()).isEqualByComparingTo("0.00");

    // Credit sale without customer must be rejected
    assertThatThrownBy(
            () ->
                saleService.confirmPaidSale(
                    wsId,
                    ownerId,
                    new ConfirmSaleRequest(
                        "no-cust-" + UUID.randomUUID(),
                        List.of(
                            new ConfirmSaleLineRequest(item.id(), 2, new BigDecimal("100.00"))),
                        null,
                        new BigDecimal("50.00"),
                        null)))
        .isInstanceOf(CustomerRequiredForCreditException.class);

    // Create two credit receipts
    SaleReceiptResponse receipt1 =
        saleService.confirmPaidSale(
            wsId,
            ownerId,
            new ConfirmSaleRequest(
                "cred-1-" + UUID.randomUUID(),
                List.of(new ConfirmSaleLineRequest(item.id(), 2, new BigDecimal("100.00"))),
                customer.id(),
                BigDecimal.ZERO,
                null));
    SaleReceiptResponse receipt2 =
        saleService.confirmPaidSale(
            wsId,
            ownerId,
            new ConfirmSaleRequest(
                "cred-2-" + UUID.randomUUID(),
                List.of(new ConfirmSaleLineRequest(item.id(), 1, new BigDecimal("100.00"))),
                customer.id(),
                BigDecimal.ZERO,
                null));

    String payRequestId = "pay-dup-" + UUID.randomUUID();
    SaleReceiptResponse firstPay =
        saleService.recordReceiptPayment(
            wsId,
            receipt1.id(),
            ownerId,
            new RecordPaymentRequest(payRequestId, new BigDecimal("80.00")));
    assertThat(firstPay.balanceDue()).isEqualByComparingTo("120.00");

    // Identical retry returns original result without deducting again
    SaleReceiptResponse retryPay =
        saleService.recordReceiptPayment(
            wsId,
            receipt1.id(),
            ownerId,
            new RecordPaymentRequest(payRequestId, new BigDecimal("80.00")));
    assertThat(retryPay.balanceDue()).isEqualByComparingTo("120.00");
    assertThat(retryPay.laterPayments()).hasSize(1);

    // Same requestId with different amount -> 409 conflict
    assertThatThrownBy(
            () ->
                saleService.recordReceiptPayment(
                    wsId,
                    receipt1.id(),
                    ownerId,
                    new RecordPaymentRequest(payRequestId, new BigDecimal("90.00"))))
        .isInstanceOf(DuplicateRequestIdConflictException.class);

    // Same requestId against different receipt -> 409 conflict
    assertThatThrownBy(
            () ->
                saleService.recordReceiptPayment(
                    wsId,
                    receipt2.id(),
                    ownerId,
                    new RecordPaymentRequest(payRequestId, new BigDecimal("80.00"))))
        .isInstanceOf(DuplicateRequestIdConflictException.class);

    // Exceeding balance or non-positive payment rejected
    assertThatThrownBy(
            () ->
                saleService.recordReceiptPayment(
                    wsId,
                    receipt1.id(),
                    ownerId,
                    new RecordPaymentRequest("over-" + UUID.randomUUID(), new BigDecimal("121.00"))))
        .isInstanceOf(ReceiptPaymentConflictException.class);
    assertThatThrownBy(
            () ->
                saleService.recordReceiptPayment(
                    wsId,
                    receipt1.id(),
                    ownerId,
                    new RecordPaymentRequest("zero-" + UUID.randomUUID(), BigDecimal.ZERO)))
        .isInstanceOf(InvalidSalePaymentException.class);
  }

  @Test
  void concurrentPaymentsAgainstFinalBalanceAllowOnlyOne() throws Exception {
    OwnerWorkspace ow = createOwnerAndWorkspace("Concurrent Payment Store");
    UUID wsId = ow.workspace().id();
    UUID ownerId = ow.ownerId();

    CustomerSummaryResponse customer =
        customerService.createCustomer(wsId, ownerId, new CreateCustomerRequest("Karan Joshi", null));
    ProductResponse item =
        inventoryService.createProduct(
            wsId,
            ownerId,
            new CreateProductRequest("Notebook", "NB-1", new BigDecimal("100.00"), 10, 2));

    SaleReceiptResponse receipt =
        saleService.confirmPaidSale(
            wsId,
            ownerId,
            new ConfirmSaleRequest(
                "conc-sale-" + UUID.randomUUID(),
                List.of(new ConfirmSaleLineRequest(item.id(), 1, new BigDecimal("100.00"))),
                customer.id(),
                BigDecimal.ZERO,
                null));

    CountDownLatch ready = new CountDownLatch(2);
    CountDownLatch start = new CountDownLatch(1);
    try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
      List<Future<Boolean>> futures = new ArrayList<>();
      for (int i = 0; i < 2; i++) {
        String reqId = "conc-pay-" + i + "-" + UUID.randomUUID();
        futures.add(
            pool.submit(
                () -> {
                  ready.countDown();
                  start.await(5, TimeUnit.SECONDS);
                  try {
                    saleService.recordReceiptPayment(
                        wsId,
                        receipt.id(),
                        ownerId,
                        new RecordPaymentRequest(reqId, new BigDecimal("100.00")));
                    return true;
                  } catch (ReceiptPaymentConflictException ex) {
                    return false;
                  }
                }));
      }

      assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
      start.countDown();

      int successes = 0;
      int conflicts = 0;
      for (Future<Boolean> f : futures) {
        if (f.get(10, TimeUnit.SECONDS)) {
          successes++;
        } else {
          conflicts++;
        }
      }
      assertThat(successes).isEqualTo(1);
      assertThat(conflicts).isEqualTo(1);
    }

    SaleReceiptResponse reloaded = saleService.getSaleReceipt(wsId, receipt.id(), ownerId);
    assertThat(reloaded.balanceDue()).isEqualByComparingTo("0.00");
    assertThat(reloaded.amountPaid()).isEqualByComparingTo("100.00");
    assertThat(reloaded.laterPayments()).hasSize(1);
  }

  @Test
  void customerReceiptAndPaymentWorkspaceIsolation() {
    OwnerWorkspace owA = createOwnerAndWorkspace("Store Alpha");
    OwnerWorkspace owB = createOwnerAndWorkspace("Store Beta");

    CustomerSummaryResponse customerA =
        customerService.createCustomer(
            owA.workspace().id(),
            owA.ownerId(),
            new CreateCustomerRequest("Alpha Customer", "9000011111"));
    ProductResponse prodA =
        inventoryService.createProduct(
            owA.workspace().id(),
            owA.ownerId(),
            new CreateProductRequest("Notebook", "NB-A", new BigDecimal("150.00"), 10, 2));
    SaleReceiptResponse receiptA =
        saleService.confirmPaidSale(
            owA.workspace().id(),
            owA.ownerId(),
            new ConfirmSaleRequest(
                "iso-sale-" + UUID.randomUUID(),
                List.of(new ConfirmSaleLineRequest(prodA.id(), 2, new BigDecimal("150.00"))),
                customerA.id(),
                BigDecimal.ZERO,
                null));

    // Cross-workspace access targeting Workspace A fails with WorkspaceAccessDeniedException
    assertThatThrownBy(
            () -> customerService.listCustomers(owA.workspace().id(), owB.ownerId(), null))
        .isInstanceOf(WorkspaceAccessDeniedException.class);
    assertThatThrownBy(
            () ->
                customerService.getCustomerDetail(
                    owA.workspace().id(), customerA.id(), owB.ownerId()))
        .isInstanceOf(WorkspaceAccessDeniedException.class);
    assertThatThrownBy(
            () ->
                saleService.recordReceiptPayment(
                    owA.workspace().id(),
                    receiptA.id(),
                    owB.ownerId(),
                    new RecordPaymentRequest("x-" + UUID.randomUUID(), new BigDecimal("10.00"))))
        .isInstanceOf(WorkspaceAccessDeniedException.class);

    // Cross-entity IDs targeting Workspace B fail with NotFound
    assertThatThrownBy(
            () ->
                customerService.getCustomerDetail(
                    owB.workspace().id(), customerA.id(), owB.ownerId()))
        .isInstanceOf(CustomerNotFoundException.class);
    assertThatThrownBy(
            () ->
                saleService.recordReceiptPayment(
                    owB.workspace().id(),
                    receiptA.id(),
                    owB.ownerId(),
                    new RecordPaymentRequest("y-" + UUID.randomUUID(), new BigDecimal("10.00"))))
        .isInstanceOf(SaleNotFoundException.class);

    ProductResponse prodB =
        inventoryService.createProduct(
            owB.workspace().id(),
            owB.ownerId(),
            new CreateProductRequest("Beta Pen", "BP-1", new BigDecimal("50.00"), 5, 1));
    assertThatThrownBy(
            () ->
                saleService.confirmPaidSale(
                    owB.workspace().id(),
                    owB.ownerId(),
                    new ConfirmSaleRequest(
                        "cross-cust-" + UUID.randomUUID(),
                        List.of(new ConfirmSaleLineRequest(prodB.id(), 1, new BigDecimal("50.00"))),
                        customerA.id(),
                        BigDecimal.ZERO,
                        null)))
        .isInstanceOf(CustomerNotFoundException.class);
  }
}
