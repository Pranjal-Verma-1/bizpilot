package com.bizpilot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bizpilot.assistant.AssistantDtos.AskRequest;
import com.bizpilot.assistant.AssistantDtos.AskResponse;
import com.bizpilot.assistant.AssistantDtos.AssistantLanguage;
import com.bizpilot.assistant.AssistantDtos.AssistantOperation;
import com.bizpilot.assistant.AssistantDtos.ReorderProductItem;
import com.bizpilot.assistant.AssistantService;
import com.bizpilot.inventory.InventoryDtos.CreateProductRequest;
import com.bizpilot.inventory.InventoryDtos.InventoryListResponse;
import com.bizpilot.inventory.InventoryDtos.ProductResponse;
import com.bizpilot.inventory.InventoryDtos.StockMovementResponse;
import com.bizpilot.inventory.InventoryDtos.UpdateProductRequest;
import com.bizpilot.inventory.InventoryService;
import com.bizpilot.sales.SaleDtos.ConfirmSaleLineRequest;
import com.bizpilot.sales.SaleDtos.ConfirmSaleRequest;
import com.bizpilot.sales.SaleDtos.SaleReceiptResponse;
import com.bizpilot.sales.SaleService;
import com.bizpilot.suppliers.SupplierDtos.CreateSupplierRequest;
import com.bizpilot.suppliers.SupplierDtos.SupplierDetailResponse;
import com.bizpilot.suppliers.SupplierDtos.SupplierLinkedProductItem;
import com.bizpilot.suppliers.SupplierDtos.SupplierSummaryResponse;
import com.bizpilot.suppliers.SupplierDtos.UpdateSupplierRequest;
import com.bizpilot.suppliers.SupplierNotFoundException;
import com.bizpilot.suppliers.SupplierService;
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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class SupplierIntegrationTest {

  @Autowired private DataSource dataSource;
  @Autowired private UserRepository userRepository;
  @Autowired private WorkspaceService workspaceService;
  @Autowired private SupplierService supplierService;
  @Autowired private InventoryService inventoryService;
  @Autowired private SaleService saleService;
  @Autowired private AssistantService assistantService;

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
                "Supplier Test Owner",
                "supplier-" + userId + "@bizpilot.local",
                "$2a$12$dummyhash"));
    createdUserIds.add(user.getId());
    WorkspaceDetailResponse workspace =
        workspaceService.createWorkspace(user.getId(), new CreateWorkspaceRequest(businessName));
    return new OwnerWorkspace(user.getId(), workspace);
  }

  @Test
  void v4ToV5MigrationPreservesExistingProductsWithNullSupplier() throws Exception {
    String tempSchema = "v4_v5_test_" + UUID.randomUUID().toString().replace("-", "");
    try {
      try (Connection conn = dataSource.getConnection();
          Statement stmt = conn.createStatement()) {
        stmt.execute("CREATE SCHEMA " + tempSchema);
      }

      Flyway.configure()
          .dataSource(dataSource)
          .schemas(tempSchema)
          .locations("classpath:db/migration")
          .target("4")
          .load()
          .migrate();

      UUID userId = UUID.randomUUID();
      UUID workspaceId = UUID.randomUUID();
      UUID productId = UUID.randomUUID();

      try (Connection conn = dataSource.getConnection()) {
        try (PreparedStatement ps =
            conn.prepareStatement(
                "INSERT INTO "
                    + tempSchema
                    + ".users (id, full_name, email, password_hash) VALUES (?, ?, ?, ?)")) {
          ps.setObject(1, userId);
          ps.setString(2, "Legacy Owner");
          ps.setString(3, "legacy-" + userId + "@bizpilot.local");
          ps.setString(4, "$2a$12$dummyhash");
          ps.executeUpdate();
        }
        try (PreparedStatement ps =
            conn.prepareStatement(
                "INSERT INTO "
                    + tempSchema
                    + ".workspaces (id, owner_id, business_name) VALUES (?, ?, ?)")) {
          ps.setObject(1, workspaceId);
          ps.setObject(2, userId);
          ps.setString(3, "Legacy Store");
          ps.executeUpdate();
        }
        try (PreparedStatement ps =
            conn.prepareStatement(
                "INSERT INTO "
                    + tempSchema
                    + ".products (id, workspace_id, name, sku, selling_price, stock_on_hand, low_stock_threshold) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
          ps.setObject(1, productId);
          ps.setObject(2, workspaceId);
          ps.setString(3, "Legacy Notebook");
          ps.setString(4, "LEG-01");
          ps.setBigDecimal(5, new BigDecimal("120.00"));
          ps.setInt(6, 8);
          ps.setInt(7, 10);
          ps.executeUpdate();
        }
      }

      Flyway.configure()
          .dataSource(dataSource)
          .schemas(tempSchema)
          .locations("classpath:db/migration")
          .load()
          .migrate();

      try (Connection conn = dataSource.getConnection();
          PreparedStatement ps =
              conn.prepareStatement(
                  "SELECT name, stock_on_hand, preferred_supplier_id FROM "
                      + tempSchema
                      + ".products WHERE id = ?")) {
        ps.setObject(1, productId);
        try (ResultSet rs = ps.executeQuery()) {
          assertThat(rs.next()).isTrue();
          assertThat(rs.getString("name")).isEqualTo("Legacy Notebook");
          assertThat(rs.getInt("stock_on_hand")).isEqualTo(8);
          assertThat(rs.getObject("preferred_supplier_id")).isNull();
        }
      }
    } finally {
      try (Connection conn = dataSource.getConnection();
          Statement stmt = conn.createStatement()) {
        stmt.execute("DROP SCHEMA IF EXISTS " + tempSchema + " CASCADE");
      }
    }
  }

  @Test
  void shreeStationeryReorderReviewEditAndClearPreservesStockMovementsAndReceipts() {
    OwnerWorkspace ow = createOwnerAndWorkspace("Shree Book Mart");
    UUID wsId = ow.workspace().id();
    UUID ownerId = ow.ownerId();

    SupplierSummaryResponse shree =
        supplierService.createSupplier(
            wsId,
            ownerId,
            new CreateSupplierRequest(
                "Shree Stationery", "Ramesh", "9876543210", "Main paper supplier"));

    ProductResponse notebook =
        inventoryService.createProduct(
            wsId,
            ownerId,
            new CreateProductRequest(
                "A5 notebook", "NB-A5", new BigDecimal("200.00"), 10, 10, shree.id()));
    assertThat(notebook.preferredSupplierId()).isEqualTo(shree.id());
    assertThat(notebook.preferredSupplierName()).isEqualTo("Shree Stationery");

    // Confirm a sale of 1 unit so stock drops to 9 (threshold 10) and a receipt exists.
    SaleReceiptResponse receipt =
        saleService.confirmPaidSale(
            wsId,
            ownerId,
            new ConfirmSaleRequest(
                UUID.randomUUID().toString(),
                List.of(new ConfirmSaleLineRequest(notebook.id(), 1, new BigDecimal("200.00")))));

    AskResponse reorderResponse =
        assistantService.ask(
            wsId,
            ownerId,
            new AskRequest(
                "Which products need reordering?",
                AssistantOperation.REORDER_STOCK_REVIEW,
                AssistantLanguage.ENGLISH));
    assertThat(reorderResponse.operation()).isEqualTo(AssistantOperation.REORDER_STOCK_REVIEW);
    assertThat(reorderResponse.reorderReview()).isNotNull();
    ReorderProductItem flagged =
        reorderResponse.reorderReview().products().stream()
            .filter(p -> p.productId().equals(notebook.id()))
            .findFirst()
            .orElseThrow();
    assertThat(flagged.stockOnHand()).isEqualTo(9);
    assertThat(flagged.lowStockThreshold()).isEqualTo(10);
    assertThat(flagged.preferredSupplierId()).isEqualTo(shree.id());
    assertThat(flagged.preferredSupplierName()).isEqualTo("Shree Stationery");

    // Supplier detail shows linked product.
    SupplierDetailResponse detail =
        supplierService.getSupplierDetail(wsId, shree.id(), ownerId);
    assertThat(detail.linkedProducts())
        .extracting(SupplierLinkedProductItem::id)
        .containsExactly(notebook.id());

    // Edit supplier phone number.
    SupplierSummaryResponse updatedSupplier =
        supplierService.updateSupplier(
            wsId,
            shree.id(),
            ownerId,
            new UpdateSupplierRequest(
                "Shree Stationery", "Ramesh", "9123456789", "Updated phone"));
    assertThat(updatedSupplier.phone()).isEqualTo("9123456789");

    // Clear preferred supplier on the product and verify stock, movements, price & receipt remain intact.
    ProductResponse cleared =
        inventoryService.updateProduct(
            wsId,
            notebook.id(),
            ownerId,
            new UpdateProductRequest(
                "A5 notebook", "NB-A5", new BigDecimal("200.00"), 10, null));
    assertThat(cleared.preferredSupplierId()).isNull();
    assertThat(cleared.preferredSupplierName()).isNull();
    assertThat(cleared.stockOnHand()).isEqualTo(9);
    assertThat(cleared.sellingPrice()).isEqualByComparingTo("200.00");

    List<StockMovementResponse> movements =
        inventoryService.listMovements(wsId, notebook.id(), ownerId);
    assertThat(movements).hasSize(2);

    SaleReceiptResponse reloadedReceipt = saleService.getSaleReceipt(wsId, receipt.id(), ownerId);
    assertThat(reloadedReceipt.totalAmount()).isEqualByComparingTo("200.00");
    assertThat(reloadedReceipt.lines()).hasSize(1);

    InventoryListResponse noneFiltered =
        inventoryService.listProducts(wsId, ownerId, null, false, "NONE");
    assertThat(noneFiltered.products()).extracting(ProductResponse::id).containsExactly(notebook.id());

    InventoryListResponse shreeFiltered =
        inventoryService.listProducts(wsId, ownerId, null, false, shree.id().toString());
    assertThat(shreeFiltered.products()).isEmpty();

    AskResponse reorderAfterClear =
        assistantService.ask(
            wsId,
            ownerId,
            new AskRequest(
                "Which products need reordering?",
                AssistantOperation.REORDER_STOCK_REVIEW,
                AssistantLanguage.ENGLISH));
    ReorderProductItem flaggedAfterClear =
        reorderAfterClear.reorderReview().products().stream()
            .filter(p -> p.productId().equals(notebook.id()))
            .findFirst()
            .orElseThrow();
    assertThat(flaggedAfterClear.stockOnHand()).isEqualTo(9);
    assertThat(flaggedAfterClear.preferredSupplierId()).isNull();
    assertThat(flaggedAfterClear.preferredSupplierName()).isNull();
  }

  @Test
  void duplicateSupplierNamesSearchAndCrossWorkspaceIsolation() {
    OwnerWorkspace wsA = createOwnerAndWorkspace("Workspace A");
    OwnerWorkspace wsB = createOwnerAndWorkspace("Workspace B");

    SupplierSummaryResponse apex1 =
        supplierService.createSupplier(
            wsA.workspace().id(),
            wsA.ownerId(),
            new CreateSupplierRequest("Apex Distributors", "Asha", "9000011111", null));
    SupplierSummaryResponse apex2 =
        supplierService.createSupplier(
            wsA.workspace().id(),
            wsA.ownerId(),
            new CreateSupplierRequest("Apex Distributors", "Vikram", "9000022222", null));

    assertThat(apex1.id()).isNotEqualTo(apex2.id());
    assertThat(supplierService.listSuppliers(wsA.workspace().id(), wsA.ownerId(), "Apex"))
        .hasSize(2);
    assertThat(
            supplierService.listSuppliers(wsA.workspace().id(), wsA.ownerId(), "Vikram"))
        .extracting(SupplierSummaryResponse::id)
        .containsExactly(apex2.id());
    assertThat(
            supplierService.listSuppliers(wsA.workspace().id(), wsA.ownerId(), "9000011111"))
        .extracting(SupplierSummaryResponse::id)
        .containsExactly(apex1.id());

    // Cross-workspace supplier assignment must fail.
    SupplierSummaryResponse wsBSupplier =
        supplierService.createSupplier(
            wsB.workspace().id(),
            wsB.ownerId(),
            new CreateSupplierRequest("Other WS Supplier", null, null, null));

    assertThatThrownBy(
            () ->
                inventoryService.createProduct(
                    wsA.workspace().id(),
                    wsA.ownerId(),
                    new CreateProductRequest(
                        "Pen", "PEN-1", new BigDecimal("10.00"), 5, 2, wsBSupplier.id())))
        .isInstanceOf(SupplierNotFoundException.class);

    assertThatThrownBy(
            () ->
                supplierService.getSupplierDetail(
                    wsB.workspace().id(), wsBSupplier.id(), wsA.ownerId()))
        .isInstanceOf(WorkspaceAccessDeniedException.class);
  }
}
