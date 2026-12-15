package com.bizpilot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bizpilot.assistant.AssistantDtos.AskResponse;
import com.bizpilot.assistant.AssistantDtos.AssistantLanguage;
import com.bizpilot.assistant.AssistantDtos.AssistantOperation;
import com.bizpilot.assistant.GeminiQuestionClassifier;
import com.bizpilot.common.BusinessDateUtils;
import com.bizpilot.customers.CustomerDtos.CustomerDetailResponse;
import com.bizpilot.customers.CustomerDtos.CustomerReceiptSummary;
import com.bizpilot.customers.CustomerDtos.CustomerSummaryResponse;
import com.bizpilot.demo.DemoWorkspaceService;
import com.bizpilot.inventory.InventoryDtos.InventoryListResponse;
import com.bizpilot.inventory.InventoryDtos.ProductResponse;
import com.bizpilot.inventory.InventoryDtos.ProductStatus;
import com.bizpilot.inventory.InventoryDtos.StockMovementResponse;
import com.bizpilot.overview.OverviewDtos.WorkspaceOverviewResponse;
import com.bizpilot.sales.SaleDtos.SalePaymentResponse;
import com.bizpilot.sales.SaleDtos.SaleReceiptResponse;
import com.bizpilot.sales.SaleDtos.SaleSummaryResponse;
import com.bizpilot.security.BizPilotUserDetails;
import com.bizpilot.suppliers.SupplierDtos.SupplierDetailResponse;
import com.bizpilot.suppliers.SupplierDtos.SupplierSummaryResponse;
import com.bizpilot.user.UserEntity;
import com.bizpilot.user.UserRepository;
import com.bizpilot.workspace.WorkspaceDtos.CreateWorkspaceRequest;
import com.bizpilot.workspace.WorkspaceDtos.WorkspaceDetailResponse;
import com.bizpilot.workspace.WorkspaceService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
class DemoWorkspaceIntegrationTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private ObjectMapper objectMapper;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserRepository userRepository;
  @Autowired private WorkspaceService workspaceService;
  @MockitoBean private GeminiQuestionClassifier geminiClassifier;

  private final List<UUID> createdUserIds = new ArrayList<>();

  @AfterEach
  void cleanupCreatedUsers() {
    if (!createdUserIds.isEmpty()) {
      userRepository.deleteAllById(createdUserIds);
      createdUserIds.clear();
    }
  }

  @Test
  void demoDatasetIsMathematicallyConsistentAndClockRelative() throws Exception {
    WorkspaceDetailResponse workspace =
        readJson(
            mockMvc.perform(get("/api/demo/workspace")).andExpect(status().isOk()).andReturn(),
            WorkspaceDetailResponse.class);
    assertThat(workspace.id()).isEqualTo(DemoWorkspaceService.DEMO_WORKSPACE_ID);
    assertThat(workspace.businessName()).isEqualTo("Patel Stores");

    WorkspaceOverviewResponse overview =
        readJson(
            mockMvc.perform(get("/api/demo/overview")).andExpect(status().isOk()).andReturn(),
            WorkspaceOverviewResponse.class);

    InventoryListResponse inventory =
        readJson(
            mockMvc.perform(get("/api/demo/products")).andExpect(status().isOk()).andReturn(),
            InventoryListResponse.class);
    assertThat(inventory.products()).hasSizeBetween(12, 15);
    assertThat(inventory.products()).hasSize(13);
    assertThat(inventory.needsAttentionCount()).isEqualTo(4);
    assertThat(overview.totalProducts()).isEqualTo(13);

    Set<String> skus = new HashSet<>();
    int computedNeedsAttention = 0;
    for (ProductResponse p : inventory.products()) {
      assertThat(skus.add(p.sku().toLowerCase())).isTrue();
      if (p.stockOnHand() == 0) {
        assertThat(p.status()).isEqualTo(ProductStatus.OUT_OF_STOCK);
        computedNeedsAttention++;
      } else if (p.stockOnHand() <= p.lowStockThreshold()) {
        assertThat(p.status()).isEqualTo(ProductStatus.LOW_STOCK);
        computedNeedsAttention++;
      } else {
        assertThat(p.status()).isEqualTo(ProductStatus.IN_STOCK);
      }

      List<StockMovementResponse> movements =
          readList(
              mockMvc
                  .perform(get("/api/demo/products/" + p.id() + "/movements"))
                  .andExpect(status().isOk())
                  .andReturn(),
              new TypeReference<>() {});
      assertThat(movements).isNotEmpty();
      int netUnits = movements.stream().mapToInt(StockMovementResponse::quantityDelta).sum();
      assertThat(netUnits).isEqualTo(p.stockOnHand());
    }
    assertThat(computedNeedsAttention).isEqualTo(4);

    // Filter checks
    InventoryListResponse needsAttentionList =
        readJson(
            mockMvc
                .perform(get("/api/demo/products").param("needsAttention", "true"))
                .andExpect(status().isOk())
                .andReturn(),
            InventoryListResponse.class);
    assertThat(needsAttentionList.products()).hasSize(4);

    InventoryListResponse unassignedList =
        readJson(
            mockMvc
                .perform(get("/api/demo/products").param("supplierFilter", "NONE"))
                .andExpect(status().isOk())
                .andReturn(),
            InventoryListResponse.class);
    assertThat(unassignedList.products())
        .allSatisfy(p -> assertThat(p.preferredSupplierId()).isNull());

    // Suppliers check
    List<SupplierSummaryResponse> suppliers =
        readList(
            mockMvc.perform(get("/api/demo/suppliers")).andExpect(status().isOk()).andReturn(),
            new TypeReference<>() {});
    assertThat(suppliers).hasSize(3);
    int totalLinked = 0;
    for (SupplierSummaryResponse s : suppliers) {
      SupplierDetailResponse detail =
          readJson(
              mockMvc
                  .perform(get("/api/demo/suppliers/" + s.id()))
                  .andExpect(status().isOk())
                  .andReturn(),
              SupplierDetailResponse.class);
      assertThat(detail.linkedProducts()).hasSize((int) s.linkedProductsCount());
      totalLinked += detail.linkedProducts().size();
    }
    assertThat(totalLinked + unassignedList.products().size()).isEqualTo(inventory.products().size());

    // Customers & receivables consistency
    List<CustomerSummaryResponse> customers =
        readList(
            mockMvc.perform(get("/api/demo/customers")).andExpect(status().isOk()).andReturn(),
            new TypeReference<>() {});
    assertThat(customers).hasSize(5);

    BigDecimal customerOutstandingSum = BigDecimal.ZERO;
    BigDecimal customerOverdueSum = BigDecimal.ZERO;
    for (CustomerSummaryResponse c : customers) {
      CustomerDetailResponse detail =
          readJson(
              mockMvc
                  .perform(get("/api/demo/customers/" + c.id()))
                  .andExpect(status().isOk())
                  .andReturn(),
              CustomerDetailResponse.class);
      BigDecimal openSum =
          detail.openReceipts().stream()
              .map(CustomerReceiptSummary::balanceDue)
              .reduce(BigDecimal.ZERO, BigDecimal::add);
      BigDecimal overdueSum =
          detail.openReceipts().stream()
              .filter(CustomerReceiptSummary::overdue)
              .map(CustomerReceiptSummary::balanceDue)
              .reduce(BigDecimal.ZERO, BigDecimal::add);
      assertThat(openSum).isEqualByComparingTo(c.totalOutstanding());
      assertThat(overdueSum).isEqualByComparingTo(c.overdueAmount());
      customerOutstandingSum = customerOutstandingSum.add(openSum);
      customerOverdueSum = customerOverdueSum.add(overdueSum);
    }
    assertThat(customerOutstandingSum).isEqualByComparingTo(overview.outstandingNow());
    assertThat(customerOverdueSum).isEqualByComparingTo(overview.overdueNow());

    // Sales & payments consistency across all 7 IST calendar days
    List<SaleSummaryResponse> sales =
        readList(
            mockMvc.perform(get("/api/demo/sales")).andExpect(status().isOk()).andReturn(),
            new TypeReference<>() {});
    LocalDate today = overview.businessDate();
    Set<LocalDate> coveredLast7Days = new HashSet<>();
    BigDecimal todaySalesSum = BigDecimal.ZERO;
    int todayReceiptCount = 0;
    BigDecimal todayCollectionsSum = BigDecimal.ZERO;
    boolean hasLaterPayment = false;

    for (SaleSummaryResponse s : sales) {
      SaleReceiptResponse receipt =
          readJson(
              mockMvc
                  .perform(get("/api/demo/sales/" + s.id()))
                  .andExpect(status().isOk())
                  .andReturn(),
              SaleReceiptResponse.class);
      LocalDate saleDate =
          receipt.createdAt().atZone(BusinessDateUtils.BUSINESS_ZONE).toLocalDate();
      if (!saleDate.isBefore(today.minusDays(6)) && !saleDate.isAfter(today)) {
        coveredLast7Days.add(saleDate);
      }
      if (saleDate.equals(today)) {
        todaySalesSum = todaySalesSum.add(receipt.totalAmount());
        todayReceiptCount++;
        todayCollectionsSum = todayCollectionsSum.add(receipt.initialPaidAmount());
      }
      BigDecimal laterSum = BigDecimal.ZERO;
      for (SalePaymentResponse payment : receipt.laterPayments()) {
        laterSum = laterSum.add(payment.amount());
        if ("LATER_PAYMENT".equals(payment.paymentType())) {
          hasLaterPayment = true;
        }
        LocalDate payDate =
            payment.paidAt().atZone(BusinessDateUtils.BUSINESS_ZONE).toLocalDate();
        if (payDate.equals(today)) {
          todayCollectionsSum = todayCollectionsSum.add(payment.amount());
        }
      }
      BigDecimal paymentSum = receipt.initialPaidAmount().add(laterSum);
      assertThat(paymentSum).isEqualByComparingTo(receipt.amountPaid());
      assertThat(receipt.totalAmount().subtract(paymentSum))
          .isEqualByComparingTo(receipt.balanceDue());
    }

    assertThat(coveredLast7Days).hasSize(7);
    assertThat(hasLaterPayment).isTrue();
    assertThat(todaySalesSum).isEqualByComparingTo(overview.salesTodayAmount());
    assertThat(todayReceiptCount).isEqualTo(overview.salesTodayCount());
    assertThat(todayCollectionsSum).isEqualByComparingTo(overview.paymentsReceivedToday());
    assertThat(overview.recentActivity()).isNotEmpty();

    // Clock-relative check with future fixed clock
    Clock futureClock =
        Clock.fixed(Instant.parse("2027-02-15T06:00:00Z"), BusinessDateUtils.BUSINESS_ZONE);
    DemoWorkspaceService shiftedService = new DemoWorkspaceService(futureClock);
    WorkspaceOverviewResponse shiftedOverview = shiftedService.getOverview();
    assertThat(shiftedOverview.businessDate()).isEqualTo(LocalDate.of(2027, 2, 15));
    assertThat(shiftedOverview.salesTodayAmount()).isEqualByComparingTo(overview.salesTodayAmount());
    assertThat(shiftedOverview.outstandingNow()).isEqualByComparingTo(overview.outstandingNow());
  }

  @Test
  void demoAssistantSupportsAllFiveOperationsInEnglishAndHinglishWithoutGeminiCalls()
      throws Exception {
    long dailyBudgetRowsBefore = countRows("gemini_daily_usage");
    WorkspaceOverviewResponse overview =
        readJson(
            mockMvc.perform(get("/api/demo/overview")).andExpect(status().isOk()).andReturn(),
            WorkspaceOverviewResponse.class);

    for (AssistantLanguage language : AssistantLanguage.values()) {
      // 1. TODAY_SALES_AND_COLLECTIONS
      AskResponse todayResp =
          readJson(
              mockMvc
                  .perform(
                      get("/api/demo/assistant")
                          .param("operation", AssistantOperation.TODAY_SALES_AND_COLLECTIONS.name())
                          .param("language", language.name()))
                  .andExpect(status().isOk())
                  .andReturn(),
              AskResponse.class);
      assertThat(todayResp.status()).isEqualTo("ANSWERED");
      assertThat(todayResp.language()).isEqualTo(language);
      assertThat(todayResp.todaySales().salesTodayAmount())
          .isEqualByComparingTo(overview.salesTodayAmount());
      assertThat(todayResp.todaySales().paymentsReceivedToday())
          .isEqualByComparingTo(overview.paymentsReceivedToday());
      assertThat(todayResp.todaySales().salesTodayCount())
          .isEqualTo(overview.salesTodayCount());

      // 2. REORDER_STOCK_REVIEW
      AskResponse reorderResp =
          readJson(
              mockMvc
                  .perform(
                      get("/api/demo/assistant")
                          .param("operation", AssistantOperation.REORDER_STOCK_REVIEW.name())
                          .param("language", language.name()))
                  .andExpect(status().isOk())
                  .andReturn(),
              AskResponse.class);
      assertThat(reorderResp.status()).isEqualTo("ANSWERED");
      assertThat(reorderResp.reorderReview().totalFlaggedProducts()).isEqualTo(4);
      assertThat(reorderResp.reorderReview().products()).hasSize(4);

      // 3. OVERDUE_CUSTOMERS
      AskResponse overdueResp =
          readJson(
              mockMvc
                  .perform(
                      get("/api/demo/assistant")
                          .param("operation", AssistantOperation.OVERDUE_CUSTOMERS.name())
                          .param("language", language.name()))
                  .andExpect(status().isOk())
                  .andReturn(),
              AskResponse.class);
      assertThat(overdueResp.status()).isEqualTo("ANSWERED");
      assertThat(overdueResp.overdueCustomers().totalOverdueAmount())
          .isEqualByComparingTo(overview.overdueNow());

      // 4. OUTSTANDING_CUSTOMERS
      AskResponse outstandingResp =
          readJson(
              mockMvc
                  .perform(
                      get("/api/demo/assistant")
                          .param("operation", AssistantOperation.OUTSTANDING_CUSTOMERS.name())
                          .param("language", language.name()))
                  .andExpect(status().isOk())
                  .andReturn(),
              AskResponse.class);
      assertThat(outstandingResp.status()).isEqualTo("ANSWERED");
      assertThat(outstandingResp.outstandingCustomers().totalOutstandingAmount())
          .isEqualByComparingTo(overview.outstandingNow());
      assertThat(outstandingResp.outstandingCustomers().totalOverdueAmount())
          .isEqualByComparingTo(overview.overdueNow());

      // 5. TOP_SELLING_PRODUCTS
      AskResponse topResp =
          readJson(
              mockMvc
                  .perform(
                      get("/api/demo/assistant")
                          .param("operation", AssistantOperation.TOP_SELLING_PRODUCTS.name())
                          .param("language", language.name()))
                  .andExpect(status().isOk())
                  .andReturn(),
              AskResponse.class);
      assertThat(topResp.status()).isEqualTo("ANSWERED");
      assertThat(topResp.topSellingProducts().startDate())
          .isEqualTo(overview.businessDate().minusDays(6));
      assertThat(topResp.topSellingProducts().endDate()).isEqualTo(overview.businessDate());
      assertThat(topResp.topSellingProducts().products()).hasSize(5);
    }

    // Unsupported simulated query guidance
    mockMvc
        .perform(
            get("/api/demo/assistant")
                .param("operation", AssistantOperation.UNSUPPORTED.name())
                .param("language", AssistantLanguage.ENGLISH.name()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("UNSUPPORTED"))
        .andExpect(jsonPath("$.examples.length()").value(5));

    verifyNoInteractions(geminiClassifier);
    assertThat(countRows("gemini_daily_usage")).isEqualTo(dailyBudgetRowsBefore);
  }

  @Test
  void demoEndpointsAreStrictlyReadOnlyAndCreateNoSessionsOrDatabaseRows() throws Exception {
    long usersBefore = countRows("users");
    long workspacesBefore = countRows("workspaces");
    long productsBefore = countRows("products");
    long salesBefore = countRows("sales");

    MvcResult getResult =
        mockMvc
            .perform(get("/api/demo/overview"))
            .andExpect(status().isOk())
            .andExpect(header().exists("Content-Security-Policy"))
            .andExpect(header().doesNotExist("Set-Cookie"))
            .andReturn();
    assertThat(getResult.getRequest().getSession(false)).isNull();

    mockMvc
        .perform(head("/api/demo/overview"))
        .andExpect(status().isOk())
        .andExpect(header().doesNotExist("Set-Cookie"));
    mockMvc
        .perform(head("/api/demo/products"))
        .andExpect(status().isOk())
        .andExpect(header().doesNotExist("Set-Cookie"));

    // Bounded query parameters reject oversized q / supplierFilter inputs cleanly
    mockMvc
        .perform(get("/api/demo/products").param("q", "a".repeat(161)))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(get("/api/demo/customers").param("q", "b".repeat(161)))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(get("/api/demo/products").param("supplierFilter", "s".repeat(65)))
        .andExpect(status().isBadRequest());

    // Non-GET/HEAD HTTP methods against /api/demo/** must be denied
    mockMvc
        .perform(
            post("/api/demo/products")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(
            patch("/api/demo/products/" + UUID.randomUUID())
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(
            put("/api/demo/customers/" + UUID.randomUUID())
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(delete("/api/demo/sales/" + UUID.randomUUID()).with(csrf()))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(
            post("/api/demo/assistant")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":\"test\"}"))
        .andExpect(status().isForbidden());

    assertThat(countRows("users")).isEqualTo(usersBefore);
    assertThat(countRows("workspaces")).isEqualTo(workspacesBefore);
    assertThat(countRows("products")).isEqualTo(productsBefore);
    assertThat(countRows("sales")).isEqualTo(salesBefore);
    verifyNoInteractions(geminiClassifier);
  }

  @Test
  void demoAndRealWorkspacesAreStrictlyIsolated() throws Exception {
    UUID userId = UUID.randomUUID();
    UserEntity owner =
        userRepository.saveAndFlush(
            new UserEntity(
                userId,
                "Isolation Owner",
                "demo-iso-" + userId + "@bizpilot.local",
                "$2a$12$dummyhashdummyhashdummyhashdummyhashdummyhashdummy"));
    createdUserIds.add(owner.getId());

    WorkspaceDetailResponse realWorkspace =
        workspaceService.createWorkspace(
            owner.getId(), new CreateWorkspaceRequest("Private Real Shop"));

    // Anonymous demo visitor cannot read real workspace
    mockMvc
        .perform(get("/api/workspaces/" + realWorkspace.id() + "/overview"))
        .andExpect(status().isUnauthorized());

    // Demo endpoints never expose Private Real Shop
    mockMvc
        .perform(get("/api/demo/workspace"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.businessName").value("Patel Stores"));

    // Authenticated real user cannot hit /api/workspaces/{DEMO_WORKSPACE_ID}/**
    BizPilotUserDetails principal = new BizPilotUserDetails(owner);
    mockMvc
        .perform(
            get("/api/workspaces/" + DemoWorkspaceService.DEMO_WORKSPACE_ID + "/overview")
                .with(user(principal)))
        .andExpect(status().isNotFound());
    mockMvc
        .perform(
            post("/api/workspaces/" + DemoWorkspaceService.DEMO_WORKSPACE_ID + "/products")
                .with(user(principal))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"name\":\"X\",\"sku\":\"X1\",\"sellingPrice\":10,\"openingStock\":1,\"lowStockThreshold\":1}"))
        .andExpect(status().isNotFound());
  }

  @Test
  void demoSnapshotRolloverAndBoundedConcurrentReadsAreThreadSafe() throws Exception {
    // 1. Verify IST midnight date rollover cleanly refreshes the cached snapshot
    AtomicReference<Instant> clockInstant =
        new AtomicReference<>(
            LocalDate.of(2026, 12, 15)
                .atTime(23, 55)
                .atZone(BusinessDateUtils.BUSINESS_ZONE)
                .toInstant());
    Clock mutableClock =
        new Clock() {
          @Override
          public ZoneId getZone() {
            return BusinessDateUtils.BUSINESS_ZONE;
          }

          @Override
          public Clock withZone(ZoneId zone) {
            return this;
          }

          @Override
          public Instant instant() {
            return clockInstant.get();
          }
        };
    DemoWorkspaceService rolloverService = new DemoWorkspaceService(mutableClock);
    WorkspaceOverviewResponse dec15 = rolloverService.getOverview();
    WorkspaceOverviewResponse dec15Cached = rolloverService.getOverview();
    assertThat(dec15.businessDate()).isEqualTo(LocalDate.of(2026, 12, 15));
    assertThat(dec15Cached).isSameAs(dec15);

    clockInstant.set(
        LocalDate.of(2026, 12, 16)
            .atTime(0, 5)
            .atZone(BusinessDateUtils.BUSINESS_ZONE)
            .toInstant());
    WorkspaceOverviewResponse dec16 = rolloverService.getOverview();
    assertThat(dec16.businessDate()).isEqualTo(LocalDate.of(2026, 12, 16));
    assertThat(dec16).isNotSameAs(dec15);

    // 2. Small bounded concurrent read burst across demo endpoints via MockMvc
    ExecutorService pool = Executors.newFixedThreadPool(8);
    try {
      String[] paths = {
        "/api/demo/overview",
        "/api/demo/products",
        "/api/demo/sales",
        "/api/demo/customers",
        "/api/demo/suppliers",
        "/api/demo/assistant?operation=TODAY_SALES_AND_COLLECTIONS&language=ENGLISH",
        "/api/demo/assistant?operation=OUTSTANDING_CUSTOMERS&language=HINGLISH",
        "/api/demo/overview"
      };
      List<Callable<Integer>> tasks = new ArrayList<>();
      for (int i = 0; i < 16; i++) {
        String url = paths[i % paths.length];
        tasks.add(() -> mockMvc.perform(get(url)).andReturn().getResponse().getStatus());
      }
      List<Future<Integer>> results = pool.invokeAll(tasks);
      for (Future<Integer> future : results) {
        assertThat(future.get()).isEqualTo(200);
      }
    } finally {
      pool.shutdownNow();
    }
  }

  private long countRows(String table) {
    Long count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
    return count != null ? count : 0L;
  }

  private <T> T readJson(MvcResult result, Class<T> type) throws Exception {
    return objectMapper.readValue(result.getResponse().getContentAsString(), type);
  }

  private <T> List<T> readList(MvcResult result, TypeReference<List<T>> typeRef) throws Exception {
    return objectMapper.readValue(result.getResponse().getContentAsString(), typeRef);
  }
}
