package com.bizpilot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bizpilot.inventory.InventoryDtos.AdjustStockRequest;
import com.bizpilot.inventory.InventoryDtos.CreateProductRequest;
import com.bizpilot.inventory.InventoryDtos.ProductResponse;
import com.bizpilot.inventory.InventoryDtos.StockMovementResponse;
import com.bizpilot.inventory.InventoryDtos.UpdateProductRequest;
import com.bizpilot.inventory.InventoryService;
import com.bizpilot.inventory.ProductNotFoundException;
import com.bizpilot.sales.SaleDtos.ConfirmSaleLineRequest;
import com.bizpilot.sales.SaleDtos.ConfirmSaleRequest;
import com.bizpilot.sales.SaleDtos.SaleReceiptResponse;
import com.bizpilot.sales.SaleDtos.SaleSummaryResponse;
import com.bizpilot.sales.SaleInsufficientStockException;
import com.bizpilot.sales.SaleNotFoundException;
import com.bizpilot.sales.SalePriceChangedException;
import com.bizpilot.sales.SaleService;
import com.bizpilot.user.UserEntity;
import com.bizpilot.user.UserRepository;
import com.bizpilot.workspace.WorkspaceAccessDeniedException;
import com.bizpilot.workspace.WorkspaceDtos.CreateWorkspaceRequest;
import com.bizpilot.workspace.WorkspaceDtos.WorkspaceDetailResponse;
import com.bizpilot.workspace.WorkspaceService;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class SalesIntegrationTest {

  @Autowired private UserRepository userRepository;
  @Autowired private WorkspaceService workspaceService;
  @Autowired private InventoryService inventoryService;
  @Autowired private SaleService saleService;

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
                userId, "Shop Owner", "sales-" + userId + "@bizpilot.local", "$2a$12$dummyhash"));
    createdUserIds.add(user.getId());
    WorkspaceDetailResponse ws =
        workspaceService.createWorkspace(user.getId(), new CreateWorkspaceRequest(businessName));
    return new OwnerWorkspace(user.getId(), ws);
  }

  @Test
  void paidSaleCreatesReceiptLinkedMovementAndPreservesPriceSnapshot() {
    OwnerWorkspace ow = createOwnerAndWorkspace("Receipt Test Store");
    UUID wsId = ow.workspace().id();
    UUID ownerId = ow.ownerId();

    ProductResponse notebook =
        inventoryService.createProduct(
            wsId,
            ownerId,
            new CreateProductRequest("A5 notebook", "NB-A5", new BigDecimal("200.00"), 12, 10));

    // Also verify existing adjustment stays readable alongside SALE
    inventoryService.adjustStock(
        wsId, notebook.id(), ownerId, new AdjustStockRequest(1, "Extra copy"));
    inventoryService.adjustStock(
        wsId, notebook.id(), ownerId, new AdjustStockRequest(-1, "Returned"));

    SaleReceiptResponse receipt =
        saleService.confirmPaidSale(
            wsId,
            ownerId,
            new ConfirmSaleRequest(
                "req-" + UUID.randomUUID(),
                List.of(
                    new ConfirmSaleLineRequest(notebook.id(), 3, new BigDecimal("200.00")))));

    assertThat(receipt.saleReference()).startsWith("SALE-");
    assertThat(receipt.totalAmount()).isEqualByComparingTo("600.00");
    assertThat(receipt.amountPaid()).isEqualByComparingTo("600.00");
    assertThat(receipt.lines()).hasSize(1);
    assertThat(receipt.lines().getFirst().unitPrice()).isEqualByComparingTo("200.00");
    assertThat(receipt.lines().getFirst().lineTotal()).isEqualByComparingTo("600.00");

    ProductResponse updatedNotebook =
        inventoryService.listProducts(wsId, ownerId, "NB-A5", false).products().getFirst();
    assertThat(updatedNotebook.stockOnHand()).isEqualTo(9);

    List<StockMovementResponse> movements =
        inventoryService.listMovements(wsId, notebook.id(), ownerId);
    StockMovementResponse saleMovement = movements.getFirst();
    assertThat(saleMovement.movementType()).isEqualTo("SALE");
    assertThat(saleMovement.saleId()).isEqualTo(receipt.id());
    assertThat(saleMovement.quantityDelta()).isEqualTo(-3);
    assertThat(saleMovement.balanceBefore()).isEqualTo(12);
    assertThat(saleMovement.balanceAfter()).isEqualTo(9);
    assertThat(movements).extracting(StockMovementResponse::movementType)
        .containsExactly("SALE", "ADJUSTMENT", "ADJUSTMENT", "OPENING_STOCK");

    // Edit price to ₹210 -> reopened receipt MUST keep ₹200 unit price and ₹600 total
    inventoryService.updateProduct(
        wsId,
        notebook.id(),
        ownerId,
        new UpdateProductRequest("A5 notebook", "NB-A5", new BigDecimal("210.00"), 10));

    SaleReceiptResponse reopened = saleService.getSaleReceipt(wsId, receipt.id(), ownerId);
    assertThat(reopened.totalAmount()).isEqualByComparingTo("600.00");
    assertThat(reopened.lines().getFirst().unitPrice()).isEqualByComparingTo("200.00");
  }

  @Test
  void multiItemInsufficientStockRollsBackEntireSaleAndRetainsQuantities() {
    OwnerWorkspace ow = createOwnerAndWorkspace("Atomic Rollback Store");
    UUID wsId = ow.workspace().id();
    UUID ownerId = ow.ownerId();

    ProductResponse item1 =
        inventoryService.createProduct(
            wsId, ownerId, new CreateProductRequest("Notebook", "NB-1", new BigDecimal("100"), 10, 2));
    ProductResponse item2 =
        inventoryService.createProduct(
            wsId, ownerId, new CreateProductRequest("Marker", "MK-1", new BigDecimal("50"), 1, 2));

    ConfirmSaleRequest req =
        new ConfirmSaleRequest(
            "req-rollback-" + UUID.randomUUID(),
            List.of(
                new ConfirmSaleLineRequest(item1.id(), 4, new BigDecimal("100.00")),
                new ConfirmSaleLineRequest(item2.id(), 2, new BigDecimal("50.00"))));

    assertThatThrownBy(() -> saleService.confirmPaidSale(wsId, ownerId, req))
        .isInstanceOf(SaleInsufficientStockException.class)
        .satisfies(
            ex -> {
              SaleInsufficientStockException ise = (SaleInsufficientStockException) ex;
              assertThat(ise.getDetails().insufficientItems()).hasSize(1);
              assertThat(ise.getDetails().insufficientItems().getFirst().productId())
                  .isEqualTo(item2.id());
              assertThat(ise.getDetails().insufficientItems().getFirst().availableStock())
                  .isEqualTo(1);
            });

    assertThat(saleService.listRecentSales(wsId, ownerId)).isEmpty();
    assertThat(inventoryService.listProducts(wsId, ownerId, "NB-1", false).products().getFirst().stockOnHand())
        .isEqualTo(10);
    assertThat(inventoryService.listProducts(wsId, ownerId, "MK-1", false).products().getFirst().stockOnHand())
        .isEqualTo(1);
    assertThat(inventoryService.listMovements(wsId, item1.id(), ownerId)).hasSize(1);
  }

  @Test
  void idempotentRetryReturnsOriginalReceiptWithoutDoubleDeduction() {
    OwnerWorkspace ow = createOwnerAndWorkspace("Idempotent Store");
    UUID wsId = ow.workspace().id();
    UUID ownerId = ow.ownerId();

    ProductResponse item =
        inventoryService.createProduct(
            wsId, ownerId, new CreateProductRequest("A5 notebook", "NB-A5", new BigDecimal("200"), 12, 5));

    String stableRequestId = "retry-" + UUID.randomUUID();
    ConfirmSaleRequest request =
        new ConfirmSaleRequest(
            stableRequestId,
            List.of(new ConfirmSaleLineRequest(item.id(), 3, new BigDecimal("200.00"))));

    SaleReceiptResponse first = saleService.confirmPaidSale(wsId, ownerId, request);
    SaleReceiptResponse retry = saleService.confirmPaidSale(wsId, ownerId, request);

    assertThat(retry.id()).isEqualTo(first.id());
    assertThat(retry.saleReference()).isEqualTo(first.saleReference());
    assertThat(retry.totalAmount()).isEqualByComparingTo("600.00");

    ProductResponse after =
        inventoryService.listProducts(wsId, ownerId, "NB-A5", false).products().getFirst();
    assertThat(after.stockOnHand()).isEqualTo(9);
    assertThat(saleService.listRecentSales(wsId, ownerId)).hasSize(1);
  }

  @Test
  void concurrentBuyersCompetingForLastUnitAllowOnlyOneSale() throws Exception {
    OwnerWorkspace ow = createOwnerAndWorkspace("Race Sale Store");
    UUID wsId = ow.workspace().id();
    UUID ownerId = ow.ownerId();

    ProductResponse lastItem =
        inventoryService.createProduct(
            wsId, ownerId, new CreateProductRequest("Last notebook", "LAST-1", new BigDecimal("200"), 1, 1));

    CountDownLatch ready = new CountDownLatch(2);
    CountDownLatch start = new CountDownLatch(1);

    try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
      List<Future<Boolean>> futures = new ArrayList<>();
      for (int i = 0; i < 2; i++) {
        futures.add(
            pool.submit(
                () -> {
                  ready.countDown();
                  start.await(5, TimeUnit.SECONDS);
                  try {
                    saleService.confirmPaidSale(
                        wsId,
                        ownerId,
                        new ConfirmSaleRequest(
                            "buyer-" + UUID.randomUUID(),
                            List.of(
                                new ConfirmSaleLineRequest(
                                    lastItem.id(), 1, new BigDecimal("200.00")))));
                    return true;
                  } catch (SaleInsufficientStockException ex) {
                    return false;
                  }
                }));
      }

      assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
      start.countDown();

      int successes = 0;
      int failures = 0;
      for (Future<Boolean> f : futures) {
        if (Boolean.TRUE.equals(f.get(10, TimeUnit.SECONDS))) {
          successes++;
        } else {
          failures++;
        }
      }

      assertThat(successes).isEqualTo(1);
      assertThat(failures).isEqualTo(1);
    }

    ProductResponse reloaded =
        inventoryService.listProducts(wsId, ownerId, "LAST-1", false).products().getFirst();
    assertThat(reloaded.stockOnHand()).isZero();
    List<SaleSummaryResponse> recent = saleService.listRecentSales(wsId, ownerId);
    assertThat(recent).hasSize(1);
  }

  @Test
  void priceChangeBetweenReviewAndConfirmRequiresReconfirmationAndIsolationHolds() {
    OwnerWorkspace owA = createOwnerAndWorkspace("Owner A Store");
    OwnerWorkspace owB = createOwnerAndWorkspace("Owner B Store");

    ProductResponse notebook =
        inventoryService.createProduct(
            owA.workspace().id(),
            owA.ownerId(),
            new CreateProductRequest("A5 notebook", "NB-A5", new BigDecimal("200.00"), 10, 5));

    // Owner updates price after buyer reviewed cart at ₹200
    inventoryService.updateProduct(
        owA.workspace().id(),
        notebook.id(),
        owA.ownerId(),
        new UpdateProductRequest("A5 notebook", "NB-A5", new BigDecimal("225.00"), 5));

    ConfirmSaleRequest stalePriceReq =
        new ConfirmSaleRequest(
            "price-stale-" + UUID.randomUUID(),
            List.of(new ConfirmSaleLineRequest(notebook.id(), 2, new BigDecimal("200.00"))));

    assertThatThrownBy(
            () -> saleService.confirmPaidSale(owA.workspace().id(), owA.ownerId(), stalePriceReq))
        .isInstanceOf(SalePriceChangedException.class)
        .satisfies(
            ex -> {
              SalePriceChangedException pce = (SalePriceChangedException) ex;
              assertThat(pce.getDetails().revisedTotal()).isEqualByComparingTo("450.00");
            });

    // Zero sales and stock unchanged
    assertThat(saleService.listRecentSales(owA.workspace().id(), owA.ownerId())).isEmpty();
    assertThat(
            inventoryService
                .listProducts(owA.workspace().id(), owA.ownerId(), "NB-A5", false)
                .products()
                .getFirst()
                .stockOnHand())
        .isEqualTo(10);

    // Reconfirm with revised price succeeds
    SaleReceiptResponse confirmed =
        saleService.confirmPaidSale(
            owA.workspace().id(),
            owA.ownerId(),
            new ConfirmSaleRequest(
                "price-revised-" + UUID.randomUUID(),
                List.of(new ConfirmSaleLineRequest(notebook.id(), 2, new BigDecimal("225.00")))));
    assertThat(confirmed.totalAmount()).isEqualByComparingTo("450.00");

    // Workspace B isolation
    assertThatThrownBy(
            () ->
                saleService.listRecentSales(owA.workspace().id(), owB.ownerId()))
        .isInstanceOf(WorkspaceAccessDeniedException.class);
    assertThatThrownBy(
            () ->
                saleService.getSaleReceipt(
                    owA.workspace().id(), confirmed.id(), owB.ownerId()))
        .isInstanceOf(WorkspaceAccessDeniedException.class);
    assertThatThrownBy(
            () ->
                saleService.getSaleReceipt(
                    owB.workspace().id(), confirmed.id(), owB.ownerId()))
        .isInstanceOf(SaleNotFoundException.class);
    assertThatThrownBy(
            () ->
                saleService.confirmPaidSale(
                    owB.workspace().id(),
                    owB.ownerId(),
                    new ConfirmSaleRequest(
                        "cross-" + UUID.randomUUID(),
                        List.of(new ConfirmSaleLineRequest(notebook.id(), 1, null)))))
        .isInstanceOf(ProductNotFoundException.class);
  }
}
