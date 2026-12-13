package com.bizpilot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bizpilot.inventory.DuplicateSkuException;
import com.bizpilot.inventory.InsufficientStockException;
import com.bizpilot.inventory.InvalidStockAdjustmentException;
import com.bizpilot.inventory.InventoryDtos.AdjustStockRequest;
import com.bizpilot.inventory.InventoryDtos.AdjustStockResponse;
import com.bizpilot.inventory.InventoryDtos.CreateProductRequest;
import com.bizpilot.inventory.InventoryDtos.InventoryListResponse;
import com.bizpilot.inventory.InventoryDtos.ProductResponse;
import com.bizpilot.inventory.InventoryDtos.ProductStatus;
import com.bizpilot.inventory.InventoryDtos.StockMovementResponse;
import com.bizpilot.inventory.InventoryDtos.UpdateProductRequest;
import com.bizpilot.inventory.InventoryService;
import com.bizpilot.inventory.ProductNotFoundException;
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
class InventoryIntegrationTest {

  @Autowired private UserRepository userRepository;
  @Autowired private WorkspaceService workspaceService;
  @Autowired private InventoryService inventoryService;

  private final List<UUID> createdUserIds = new ArrayList<>();

  @AfterEach
  void cleanup() {
    userRepository.deleteAllById(createdUserIds);
    createdUserIds.clear();
  }

  private WorkspaceDetailResponse createOwnerAndWorkspace(String businessName) {
    UUID userId = UUID.randomUUID();
    UserEntity user =
        userRepository.saveAndFlush(
            new UserEntity(
                userId, "Test Owner", "test-" + userId + "@bizpilot.local", "$2a$12$dummyhash"));
    createdUserIds.add(user.getId());
    return workspaceService.createWorkspace(
        user.getId(), new CreateWorkspaceRequest(businessName));
  }

  @Test
  void concreteNotebookFlowSearchFilterAndEditsPreserveStock() {
    WorkspaceDetailResponse ws = createOwnerAndWorkspace("Patel Test Store");
    UUID ownerId =
        userRepository
            .findAllById(createdUserIds)
            .getFirst()
            .getId();

    // Create A5 notebook, SKU NB-A5, ₹200, opening stock 12, threshold 10
    ProductResponse created =
        inventoryService.createProduct(
            ws.id(),
            ownerId,
            new CreateProductRequest(
                "A5 notebook", "NB-A5", new BigDecimal("200.00"), 12, 10));

    assertThat(created.stockOnHand()).isEqualTo(12);
    assertThat(created.status()).isEqualTo(ProductStatus.IN_STOCK);
    assertThat(created.sellingPrice()).isEqualByComparingTo("200.00");

    // Record -2 units ("Damaged covers") -> balance 10, LOW_STOCK at exact threshold
    AdjustStockResponse adjusted =
        inventoryService.adjustStock(
            ws.id(),
            created.id(),
            ownerId,
            new AdjustStockRequest(-2, "Damaged covers"));

    assertThat(adjusted.product().stockOnHand()).isEqualTo(10);
    assertThat(adjusted.product().status()).isEqualTo(ProductStatus.LOW_STOCK);

    List<StockMovementResponse> history =
        inventoryService.listMovements(ws.id(), created.id(), ownerId);
    assertThat(history).hasSize(2);
    assertThat(history.get(0).quantityDelta()).isEqualTo(-2);
    assertThat(history.get(0).balanceBefore()).isEqualTo(12);
    assertThat(history.get(0).balanceAfter()).isEqualTo(10);
    assertThat(history.get(0).reason()).isEqualTo("Damaged covers");
    assertThat(history.get(1).movementType()).isEqualTo("OPENING_STOCK");
    assertThat(history.get(1).balanceAfter()).isEqualTo(12);

    // Edit price to ₹210 -> stock and movement history stay intact
    ProductResponse edited =
        inventoryService.updateProduct(
            ws.id(),
            created.id(),
            ownerId,
            new UpdateProductRequest("A5 notebook", "NB-A5", new BigDecimal("210"), 10));

    assertThat(edited.sellingPrice()).isEqualByComparingTo("210.00");
    assertThat(edited.stockOnHand()).isEqualTo(10);
    assertThat(inventoryService.listMovements(ws.id(), created.id(), ownerId)).hasSize(2);

    // Search by name / SKU and Needs attention filter
    ProductResponse healthy =
        inventoryService.createProduct(
            ws.id(),
            ownerId,
            new CreateProductRequest("Ballpoint pen", "PEN-01", new BigDecimal("10.00"), 50, 10));
    assertThat(healthy.status()).isEqualTo(ProductStatus.IN_STOCK);

    InventoryListResponse attentionList =
        inventoryService.listProducts(ws.id(), ownerId, null, true);
    assertThat(attentionList.totalProducts()).isEqualTo(2);
    assertThat(attentionList.needsAttentionCount()).isEqualTo(1);
    assertThat(attentionList.products()).extracting(ProductResponse::sku).containsExactly("NB-A5");

    InventoryListResponse skuSearch =
        inventoryService.listProducts(ws.id(), ownerId, "nb-a5", false);
    assertThat(skuSearch.products()).extracting(ProductResponse::sku).containsExactly("NB-A5");
  }

  @Test
  void duplicateSkuNegativeStockZeroDeltaAndCrossWorkspaceIsolation() {
    WorkspaceDetailResponse wsA = createOwnerAndWorkspace("Shop A");
    UUID ownerA = createdUserIds.get(0);
    WorkspaceDetailResponse wsB = createOwnerAndWorkspace("Shop B");
    UUID ownerB = createdUserIds.get(1);

    ProductResponse prodA =
        inventoryService.createProduct(
            wsA.id(),
            ownerA,
            new CreateProductRequest("A5 notebook", "NB-A5", new BigDecimal("200"), 5, 2));

    // Duplicate trimmed case-insensitive SKU in same workspace fails
    assertThatThrownBy(
            () ->
                inventoryService.createProduct(
                    wsA.id(),
                    ownerA,
                    new CreateProductRequest("Duplicate", " nb-a5 ", new BigDecimal("100"), 1, 1)))
        .isInstanceOf(DuplicateSkuException.class);

    // Different workspace CAN use the same SKU
    ProductResponse prodB =
        inventoryService.createProduct(
            wsB.id(),
            ownerB,
            new CreateProductRequest("A5 notebook", "NB-A5", new BigDecimal("220"), 0, 2));
    assertThat(prodB.status()).isEqualTo(ProductStatus.OUT_OF_STOCK);

    // Reject zero delta
    assertThatThrownBy(
            () ->
                inventoryService.adjustStock(
                    wsA.id(), prodA.id(), ownerA, new AdjustStockRequest(0, "No change")))
        .isInstanceOf(InvalidStockAdjustmentException.class);

    // Reject adjustment below zero
    assertThatThrownBy(
            () ->
                inventoryService.adjustStock(
                    wsA.id(), prodA.id(), ownerA, new AdjustStockRequest(-6, "Too many")))
        .isInstanceOf(InsufficientStockException.class);

    // Cross-workspace isolation
    assertThatThrownBy(() -> inventoryService.listProducts(wsA.id(), ownerB, null, false))
        .isInstanceOf(WorkspaceAccessDeniedException.class);
    assertThatThrownBy(
            () ->
                inventoryService.adjustStock(
                    wsA.id(), prodA.id(), ownerB, new AdjustStockRequest(-1, "Hack")))
        .isInstanceOf(WorkspaceAccessDeniedException.class);
    assertThatThrownBy(() -> inventoryService.listMovements(wsB.id(), prodA.id(), ownerB))
        .isInstanceOf(ProductNotFoundException.class);
  }

  @Test
  void concurrentAdjustmentsWithOneRemainingAllowExactlyOneSuccess() throws Exception {
    WorkspaceDetailResponse ws = createOwnerAndWorkspace("Concurrency Store");
    UUID ownerId = createdUserIds.getFirst();

    ProductResponse singleItem =
        inventoryService.createProduct(
            ws.id(),
            ownerId,
            new CreateProductRequest("Last notebook", "LAST-1", new BigDecimal("150"), 1, 1));

    CountDownLatch ready = new CountDownLatch(2);
    CountDownLatch start = new CountDownLatch(1);

    try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
      List<Future<Boolean>> futures = new ArrayList<>();
      for (int i = 0; i < 2; i++) {
        final int idx = i;
        futures.add(
            pool.submit(
                () -> {
                  ready.countDown();
                  start.await(5, TimeUnit.SECONDS);
                  try {
                    inventoryService.adjustStock(
                        ws.id(),
                        singleItem.id(),
                        ownerId,
                        new AdjustStockRequest(-1, "Concurrent sale #" + idx));
                    return true;
                  } catch (InsufficientStockException ex) {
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

    InventoryListResponse after = inventoryService.listProducts(ws.id(), ownerId, null, false);
    ProductResponse reloaded = after.products().getFirst();
    assertThat(reloaded.stockOnHand()).isZero();
    assertThat(reloaded.status()).isEqualTo(ProductStatus.OUT_OF_STOCK);

    List<StockMovementResponse> movements =
        inventoryService.listMovements(ws.id(), singleItem.id(), ownerId);
    assertThat(movements).hasSize(2);
    assertThat(movements.get(0).quantityDelta()).isEqualTo(-1);
    assertThat(movements.get(0).balanceAfter()).isZero();
  }
}
