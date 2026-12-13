package com.bizpilot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bizpilot.user.UserEntity;
import com.bizpilot.user.UserRepository;
import com.bizpilot.workspace.WorkspaceAccessDeniedException;
import com.bizpilot.workspace.WorkspaceDtos.CreateWorkspaceRequest;
import com.bizpilot.workspace.WorkspaceDtos.WorkspaceDetailResponse;
import com.bizpilot.workspace.WorkspaceEntity;
import com.bizpilot.workspace.WorkspaceService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class Phase2SafetyIntegrationTest {

  @Autowired private DataSource dataSource;
  @Autowired private MockMvc mockMvc;
  @Autowired private ObjectMapper objectMapper;
  @Autowired private UserRepository userRepository;
  @Autowired private WorkspaceService workspaceService;

  private final List<UUID> createdUserIds = new ArrayList<>();

  @AfterEach
  void cleanup() {
    userRepository.deleteAllById(createdUserIds);
    createdUserIds.clear();
  }

  @Test
  void v5ToV6MigrationPreservesSyntheticRecordsAndCreatesIndexes() throws Exception {
    String tempSchema = "v5_v6_test_" + UUID.randomUUID().toString().replace("-", "");
    try {
      try (Connection conn = dataSource.getConnection();
          Statement stmt = conn.createStatement()) {
        stmt.execute("CREATE SCHEMA " + tempSchema);
      }

      Flyway.configure()
          .dataSource(dataSource)
          .schemas(tempSchema)
          .locations("classpath:db/migration")
          .target("5")
          .load()
          .migrate();

      UUID userId = UUID.randomUUID();
      UUID wsId = UUID.randomUUID();
      UUID supId = UUID.randomUUID();
      UUID prodId = UUID.randomUUID();
      UUID custId = UUID.randomUUID();
      UUID saleId = UUID.randomUUID();

      try (Connection conn = dataSource.getConnection()) {
        try (PreparedStatement ps =
            conn.prepareStatement(
                "INSERT INTO "
                    + tempSchema
                    + ".users (id, full_name, email, password_hash) VALUES (?, ?, ?, ?)")) {
          ps.setObject(1, userId);
          ps.setString(2, "V5 Owner");
          ps.setString(3, "v5owner-" + userId + "@bizpilot.local");
          ps.setString(4, "$2a$12$dummyhash");
          ps.executeUpdate();
        }
        try (PreparedStatement ps =
            conn.prepareStatement(
                "INSERT INTO "
                    + tempSchema
                    + ".workspaces (id, owner_id, business_name) VALUES (?, ?, ?)")) {
          ps.setObject(1, wsId);
          ps.setObject(2, userId);
          ps.setString(3, "V5 General Store");
          ps.executeUpdate();
        }
        try (PreparedStatement ps =
            conn.prepareStatement(
                "INSERT INTO "
                    + tempSchema
                    + ".suppliers (id, workspace_id, name, phone) VALUES (?, ?, ?, ?)")) {
          ps.setObject(1, supId);
          ps.setObject(2, wsId);
          ps.setString(3, "Shree Stationery");
          ps.setString(4, "9876543210");
          ps.executeUpdate();
        }
        try (PreparedStatement ps =
            conn.prepareStatement(
                "INSERT INTO "
                    + tempSchema
                    + ".products (id, workspace_id, name, sku, selling_price, stock_on_hand, low_stock_threshold, preferred_supplier_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
          ps.setObject(1, prodId);
          ps.setObject(2, wsId);
          ps.setString(3, "A5 notebook");
          ps.setString(4, "NB-A5");
          ps.setBigDecimal(5, new BigDecimal("200.00"));
          ps.setInt(6, 9);
          ps.setInt(7, 10);
          ps.setObject(8, supId);
          ps.executeUpdate();
        }
        try (PreparedStatement ps =
            conn.prepareStatement(
                "INSERT INTO "
                    + tempSchema
                    + ".customers (id, workspace_id, name, phone) VALUES (?, ?, ?, ?)")) {
          ps.setObject(1, custId);
          ps.setObject(2, wsId);
          ps.setString(3, "Meera Traders");
          ps.setString(4, "9811122233");
          ps.executeUpdate();
        }
        try (PreparedStatement ps =
            conn.prepareStatement(
                "INSERT INTO "
                    + tempSchema
                    + ".sales (id, workspace_id, customer_id, request_id, sale_reference, total_amount, initial_paid_amount, amount_paid, balance_due, due_date) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
          ps.setObject(1, saleId);
          ps.setObject(2, wsId);
          ps.setObject(3, custId);
          ps.setString(4, "v5-sale-req");
          ps.setString(5, "SALE-1001");
          ps.setBigDecimal(6, new BigDecimal("600.00"));
          ps.setBigDecimal(7, new BigDecimal("400.00"));
          ps.setBigDecimal(8, new BigDecimal("480.00"));
          ps.setBigDecimal(9, new BigDecimal("120.00"));
          ps.setObject(10, java.sql.Date.valueOf("2026-12-06"));
          ps.executeUpdate();
        }
        try (PreparedStatement ps =
            conn.prepareStatement(
                "INSERT INTO "
                    + tempSchema
                    + ".sale_payments (id, workspace_id, sale_id, customer_id, request_id, payment_type, amount) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
          ps.setObject(1, UUID.randomUUID());
          ps.setObject(2, wsId);
          ps.setObject(3, saleId);
          ps.setObject(4, custId);
          ps.setString(5, "v5-pay-1");
          ps.setString(6, "AT_SALE");
          ps.setBigDecimal(7, new BigDecimal("400.00"));
          ps.executeUpdate();

          ps.setObject(1, UUID.randomUUID());
          ps.setObject(2, wsId);
          ps.setObject(3, saleId);
          ps.setObject(4, custId);
          ps.setString(5, "v5-pay-2");
          ps.setString(6, "LATER_PAYMENT");
          ps.setBigDecimal(7, new BigDecimal("80.00"));
          ps.executeUpdate();
        }
        try (PreparedStatement ps =
            conn.prepareStatement(
                "INSERT INTO "
                    + tempSchema
                    + ".stock_movements (id, workspace_id, product_id, sale_id, movement_type, quantity_delta, balance_before, balance_after, reason) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
          ps.setObject(1, UUID.randomUUID());
          ps.setObject(2, wsId);
          ps.setObject(3, prodId);
          ps.setObject(4, null);
          ps.setString(5, "ADJUSTMENT");
          ps.setInt(6, 2);
          ps.setInt(7, 7);
          ps.setInt(8, 9);
          ps.setString(9, "Shelf recount");
          ps.executeUpdate();
        }
      }

      // Apply V6 onto the populated V5 schema
      Flyway.configure()
          .dataSource(dataSource)
          .schemas(tempSchema)
          .locations("classpath:db/migration")
          .load()
          .migrate();

      try (Connection conn = dataSource.getConnection()) {
        try (PreparedStatement ps =
            conn.prepareStatement(
                "SELECT total_amount, initial_paid_amount, amount_paid, balance_due FROM "
                    + tempSchema
                    + ".sales WHERE id = ?")) {
          ps.setObject(1, saleId);
          try (ResultSet rs = ps.executeQuery()) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getBigDecimal("total_amount")).isEqualByComparingTo("600.00");
            assertThat(rs.getBigDecimal("initial_paid_amount")).isEqualByComparingTo("400.00");
            assertThat(rs.getBigDecimal("amount_paid")).isEqualByComparingTo("480.00");
            assertThat(rs.getBigDecimal("balance_due")).isEqualByComparingTo("120.00");
          }
        }

        try (PreparedStatement ps =
            conn.prepareStatement(
                "SELECT indexname FROM pg_indexes WHERE schemaname = ? AND indexname IN ('idx_sale_payments_workspace_type_paid_at', 'idx_stock_movements_workspace_type_created', 'idx_sales_workspace_open_balance')")) {
          ps.setString(1, tempSchema);
          List<String> indexes = new ArrayList<>();
          try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
              indexes.add(rs.getString("indexname"));
            }
          }
          assertThat(indexes)
              .containsExactlyInAnyOrder(
                  "idx_sale_payments_workspace_type_paid_at",
                  "idx_stock_movements_workspace_type_created",
                  "idx_sales_workspace_open_balance");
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
  void mixedCaseEmailRegistrationLoginDuplicateAndWorkspaceOwnerId() throws Exception {
    String suffix = UUID.randomUUID().toString().substring(0, 8);
    String mixedEmail = "Mixed.Case." + suffix + "@Example.COM";
    String lowerEmail = mixedEmail.toLowerCase();
    String password = "Phase2Pass!123";

    mockMvc
        .perform(
            post("/api/auth/register")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "fullName", "Mixed Case Owner",
                            "email", mixedEmail,
                            "password", password))))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.user.email").value(lowerEmail));

    UserEntity stored = userRepository.findByEmail(lowerEmail).orElseThrow();
    createdUserIds.add(stored.getId());
    assertThat(stored.getEmail()).isEqualTo(lowerEmail);

    // Duplicate registration with differing case must be rejected cleanly (409 EMAIL_EXISTS)
    mockMvc
        .perform(
            post("/api/auth/register")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "fullName", "Duplicate Owner",
                            "email", lowerEmail,
                            "password", password))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("EMAIL_EXISTS"));

    // Login using uppercase email still authenticates via normalized exact lookup
    mockMvc
        .perform(
            post("/api/auth/login")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("email", "MIXED.CASE." + suffix + "@EXAMPLE.COM", "password", password))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.user.email").value(lowerEmail));

    // Verify WorkspaceEntity.getOwnerId() works for both newly created and re-queried workspaces
    WorkspaceDetailResponse ws =
        workspaceService.createWorkspace(
            stored.getId(), new CreateWorkspaceRequest("Owner Mapping Store"));
    WorkspaceEntity owned = workspaceService.requireOwnedWorkspace(ws.id(), stored.getId());
    assertThat(owned.getOwnerId()).isEqualTo(stored.getId());

    UUID intruderId = UUID.randomUUID();
    assertThatThrownBy(() -> workspaceService.requireOwnedWorkspace(ws.id(), intruderId))
        .isInstanceOf(WorkspaceAccessDeniedException.class);
  }
}
