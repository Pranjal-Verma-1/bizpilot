package com.bizpilot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bizpilot.assistant.AssistantDtos.AskRequest;
import com.bizpilot.assistant.AssistantDtos.AskResponse;
import com.bizpilot.assistant.AssistantDtos.AssistantLanguage;
import com.bizpilot.assistant.AssistantDtos.AssistantOperation;
import com.bizpilot.assistant.AssistantProviderUnavailableException;
import com.bizpilot.assistant.AssistantService;
import com.bizpilot.assistant.GeminiClassification;
import com.bizpilot.assistant.GeminiQuestionClassifier;
import com.bizpilot.assistant.PersistentGeminiBudgetService;
import com.bizpilot.common.BusinessDateUtils;
import com.bizpilot.customers.CustomerDtos.CreateCustomerRequest;
import com.bizpilot.customers.CustomerDtos.CustomerSummaryResponse;
import com.bizpilot.customers.CustomerService;
import com.bizpilot.inventory.InventoryDtos.CreateProductRequest;
import com.bizpilot.inventory.InventoryDtos.ProductResponse;
import com.bizpilot.inventory.InventoryDtos.UpdateProductRequest;
import com.bizpilot.inventory.InventoryService;
import com.bizpilot.overview.OverviewDtos.WorkspaceOverviewResponse;
import com.bizpilot.overview.OverviewService;
import com.bizpilot.sales.SaleDtos.ConfirmSaleLineRequest;
import com.bizpilot.sales.SaleDtos.ConfirmSaleRequest;
import com.bizpilot.sales.SaleDtos.RecordPaymentRequest;
import com.bizpilot.sales.SaleDtos.SaleReceiptResponse;
import com.bizpilot.sales.SalePaymentRepository;
import com.bizpilot.sales.SaleRepository;
import com.bizpilot.sales.SaleService;
import com.bizpilot.security.BizPilotUserDetails;
import com.bizpilot.security.InMemoryRateLimiter;
import com.bizpilot.user.UserEntity;
import com.bizpilot.user.UserRepository;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class AssistantIntegrationTest {

  static final class MutableClock extends Clock {
    private final AtomicReference<Instant> current =
        new AtomicReference<>(Instant.parse("2026-12-10T05:00:00Z"));
    private final ZoneId zone;

    MutableClock(ZoneId zone) {
      this.zone = zone;
    }

    void setIstDateTime(int year, int month, int day, int hour, int minute) {
      current.set(
          LocalDate.of(year, month, day)
              .atTime(hour, minute)
              .atZone(BusinessDateUtils.BUSINESS_ZONE)
              .toInstant());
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
  static class AssistantTestClockConfig {
    @Bean
    @Primary
    MutableClock assistantTestClock() {
      return new MutableClock(BusinessDateUtils.BUSINESS_ZONE);
    }
  }

  @Autowired private MutableClock testClock;
  @Autowired private MockMvc mockMvc;
  @Autowired private UserRepository userRepository;
  @Autowired private WorkspaceService workspaceService;
  @Autowired private InventoryService inventoryService;
  @Autowired private CustomerService customerService;
  @Autowired private SaleService saleService;
  @Autowired private SaleRepository saleRepository;
  @Autowired private SalePaymentRepository salePaymentRepository;
  @Autowired private OverviewService overviewService;
  @Autowired private AssistantService assistantService;
  @Autowired private InMemoryRateLimiter rateLimiter;
  @Autowired private PersistentGeminiBudgetService persistentGeminiBudgetService;

  @MockitoBean private GeminiQuestionClassifier geminiClassifier;

  private final List<UUID> createdUserIds = new ArrayList<>();

  @BeforeEach
  void resetMocks() {
    rateLimiter.resetAll();
    persistentGeminiBudgetService.resetAll();
    reset(geminiClassifier);
  }

  @AfterEach
  void cleanup() {
    userRepository.deleteAllById(createdUserIds);
    createdUserIds.clear();
  }

  private record OwnerWorkspace(
      UUID ownerId, BizPilotUserDetails principal, WorkspaceDetailResponse workspace) {}

  private OwnerWorkspace createOwnerAndWorkspace(String businessName) {
    UUID userId = UUID.randomUUID();
    String email = "assistant-" + userId + "@bizpilot.local";
    UserEntity user =
        userRepository.saveAndFlush(
            new UserEntity(userId, "Shop Owner", email, "$2a$12$dummyhash"));
    createdUserIds.add(user.getId());
    WorkspaceDetailResponse ws =
        workspaceService.createWorkspace(user.getId(), new CreateWorkspaceRequest(businessName));
    return new OwnerWorkspace(user.getId(), new BizPilotUserDetails(user), ws);
  }

  @Test
  void fixedDateYesterdaySaleTodayCollectionAndThreeQuestionsAgreeWithRecords() {
    // Yesterday = Day 1 (2026-12-10 11:00 IST)
    testClock.setIstDateTime(2026, 12, 10, 11, 0);
    OwnerWorkspace ow = createOwnerAndWorkspace("Ask BizPilot Store");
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

    LocalDate yesterday = LocalDate.of(2026, 12, 10);
    SaleReceiptResponse sale =
        saleService.confirmPaidSale(
            wsId,
            ownerId,
            new ConfirmSaleRequest(
                "yest-sale-" + UUID.randomUUID(),
                List.of(new ConfirmSaleLineRequest(notebooks.id(), 3, new BigDecimal("200.00"))),
                meera.id(),
                new BigDecimal("400.00"),
                yesterday));

    // Today = Day 2 (2026-12-11 10:30 IST): collect ₹80 against yesterday's receipt
    testClock.setIstDateTime(2026, 12, 11, 10, 30);
    LocalDate today = LocalDate.of(2026, 12, 11);
    saleService.recordReceiptPayment(
        wsId,
        sale.id(),
        ownerId,
        new RecordPaymentRequest("today-pay-" + UUID.randomUUID(), new BigDecimal("80.00")));

    long salesBefore = saleRepository.count();
    long paymentsBefore = salePaymentRepository.count();

    // Even when Gemini is unavailable, all three quick questions work directly
    when(geminiClassifier.classifyQuestion(anyString()))
        .thenThrow(new AssistantProviderUnavailableException("Gemini down"));

    // 1. Today's sales & collections quick question
    AskResponse todayRes =
        assistantService.ask(
            wsId,
            ownerId,
            new AskRequest(null, AssistantOperation.TODAY_SALES_AND_COLLECTIONS, AssistantLanguage.HINGLISH));
    assertThat(todayRes.status()).isEqualTo("ANSWERED");
    assertThat(todayRes.businessDate()).isEqualTo(today);
    assertThat(todayRes.todaySales().salesTodayAmount()).isEqualByComparingTo("0.00");
    assertThat(todayRes.todaySales().salesTodayCount()).isZero();
    assertThat(todayRes.todaySales().paymentsReceivedToday()).isEqualByComparingTo("80.00");
    assertThat(todayRes.explanation()).contains("purani receipts");

    // 2. Reorder stock review quick question
    AskResponse stockRes =
        assistantService.ask(
            wsId,
            ownerId,
            new AskRequest(null, AssistantOperation.REORDER_STOCK_REVIEW, AssistantLanguage.ENGLISH));
    assertThat(stockRes.status()).isEqualTo("ANSWERED");
    assertThat(stockRes.reorderReview().startDate()).isEqualTo(LocalDate.of(2026, 12, 5));
    assertThat(stockRes.reorderReview().endDate()).isEqualTo(today);
    assertThat(stockRes.reorderReview().anySalesInPeriod()).isTrue();
    assertThat(stockRes.reorderReview().products()).hasSize(1);
    assertThat(stockRes.reorderReview().products().getFirst().productId()).isEqualTo(notebooks.id());
    assertThat(stockRes.reorderReview().products().getFirst().stockOnHand()).isEqualTo(9);
    assertThat(stockRes.reorderReview().products().getFirst().lowStockThreshold()).isEqualTo(10);
    assertThat(stockRes.reorderReview().products().getFirst().unitsSoldLast7Days()).isEqualTo(3L);
    assertThat(stockRes.reorderReview().products().getFirst().advisoryNote())
        .containsIgnoringCase("Advisory");

    // 3. Overdue customers quick question
    AskResponse overdueRes =
        assistantService.ask(
            wsId,
            ownerId,
            new AskRequest(null, AssistantOperation.OVERDUE_CUSTOMERS, AssistantLanguage.HINGLISH));
    assertThat(overdueRes.status()).isEqualTo("ANSWERED");
    assertThat(overdueRes.overdueCustomers().totalOverdueAmount()).isEqualByComparingTo("120.00");
    assertThat(overdueRes.overdueCustomers().totalOverdueCustomers()).isEqualTo(1L);
    assertThat(overdueRes.overdueCustomers().customers()).hasSize(1);
    assertThat(overdueRes.overdueCustomers().customers().getFirst().customerId()).isEqualTo(meera.id());
    assertThat(overdueRes.overdueCustomers().customers().getFirst().customerName())
        .isEqualTo("Meera Shah");
    assertThat(overdueRes.overdueCustomers().customers().getFirst().overdueTotal())
        .isEqualByComparingTo("120.00");
    assertThat(overdueRes.overdueCustomers().customers().getFirst().receipts()).hasSize(1);
    assertThat(
            overdueRes.overdueCustomers().customers().getFirst().receipts().getFirst().saleId())
        .isEqualTo(sale.id());
    assertThat(
            overdueRes
                .overdueCustomers()
                .customers()
                .getFirst()
                .receipts()
                .getFirst()
                .balanceDue())
        .isEqualByComparingTo("120.00");

    // Verify no records modified
    assertThat(saleRepository.count()).isEqualTo(salesBefore);
    assertThat(salePaymentRepository.count()).isEqualTo(paymentsBefore);
    assertThat(
            inventoryService.listProducts(wsId, ownerId, "NB-A5", false).products().getFirst()
                .stockOnHand())
        .isEqualTo(9);
  }

  @Test
  void englishHinglishAndUnsupportedMockedGeminiRoutingWithZeroSideEffects() {
    testClock.setIstDateTime(2026, 12, 11, 12, 0);
    OwnerWorkspace ow = createOwnerAndWorkspace("Routing Language Store");
    UUID wsId = ow.workspace().id();
    UUID ownerId = ow.ownerId();

    ProductResponse item =
        inventoryService.createProduct(
            wsId,
            ownerId,
            new CreateProductRequest("Notebook", "NB-1", new BigDecimal("100.00"), 10, 5));
    CustomerSummaryResponse cust =
        customerService.createCustomer(
            wsId, ownerId, new CreateCustomerRequest("Rohan", "9999900000"));
    saleService.confirmPaidSale(
        wsId,
        ownerId,
        new ConfirmSaleRequest(
            "s1-" + UUID.randomUUID(),
            List.of(new ConfirmSaleLineRequest(item.id(), 2, new BigDecimal("100.00"))),
            cust.id(),
            new BigDecimal("100.00"),
            LocalDate.of(2026, 12, 10)));

    when(geminiClassifier.classifyQuestion("How much did we sell today and receive?"))
        .thenReturn(
            new GeminiClassification(
                AssistantOperation.TODAY_SALES_AND_COLLECTIONS, AssistantLanguage.ENGLISH));
    when(geminiClassifier.classifyQuestion("Aaj kitni bikri hui aur kitna paisa mila?"))
        .thenReturn(
            new GeminiClassification(
                AssistantOperation.TODAY_SALES_AND_COLLECTIONS, AssistantLanguage.HINGLISH));
    when(geminiClassifier.classifyQuestion("What is the weather in Mumbai?"))
        .thenReturn(
            new GeminiClassification(AssistantOperation.UNSUPPORTED, AssistantLanguage.ENGLISH));

    AskResponse enRes =
        assistantService.ask(
            wsId, ownerId, new AskRequest("How much did we sell today and receive?", null, null));
    assertThat(enRes.language()).isEqualTo(AssistantLanguage.ENGLISH);
    assertThat(enRes.todaySales().salesTodayAmount()).isEqualByComparingTo("200.00");
    assertThat(enRes.explanation()).contains("earlier sales");

    AskResponse hiRes =
        assistantService.ask(
            wsId, ownerId, new AskRequest("Aaj kitni bikri hui aur kitna paisa mila?", null, null));
    assertThat(hiRes.language()).isEqualTo(AssistantLanguage.HINGLISH);
    assertThat(hiRes.todaySales().salesTodayAmount()).isEqualByComparingTo("200.00");
    assertThat(hiRes.headline()).contains("bikri");

    AskResponse unsupportedRes =
        assistantService.ask(
            wsId, ownerId, new AskRequest("What is the weather in Mumbai?", null, null));
    assertThat(unsupportedRes.status()).isEqualTo("UNSUPPORTED");
    assertThat(unsupportedRes.operation()).isEqualTo(AssistantOperation.UNSUPPORTED);
    assertThat(unsupportedRes.examples()).hasSize(5);
  }

  @Test
  void emptyWorkspaceAndOverdueCustomerGroupingAndTruncationLimits() {
    testClock.setIstDateTime(2026, 12, 11, 14, 0);
    OwnerWorkspace emptyOw = createOwnerAndWorkspace("Empty Ask Store");

    AskResponse emptyToday =
        assistantService.ask(
            emptyOw.workspace().id(),
            emptyOw.ownerId(),
            new AskRequest(
                null, AssistantOperation.TODAY_SALES_AND_COLLECTIONS, AssistantLanguage.ENGLISH));
    assertThat(emptyToday.emptyResult()).isTrue();

    AskResponse emptyReorder =
        assistantService.ask(
            emptyOw.workspace().id(),
            emptyOw.ownerId(),
            new AskRequest(
                null, AssistantOperation.REORDER_STOCK_REVIEW, AssistantLanguage.ENGLISH));
    assertThat(emptyReorder.emptyResult()).isTrue();
    assertThat(emptyReorder.reorderReview().anySalesInPeriod()).isFalse();
    assertThat(emptyReorder.explanation()).contains("No sales were recorded");

    AskResponse emptyOverdue =
        assistantService.ask(
            emptyOw.workspace().id(),
            emptyOw.ownerId(),
            new AskRequest(
                null, AssistantOperation.OVERDUE_CUSTOMERS, AssistantLanguage.ENGLISH));
    assertThat(emptyOverdue.emptyResult()).isTrue();
    assertThat(emptyOverdue.overdueCustomers().totalOverdueCustomers()).isZero();

    // Multi-customer & multi-receipt grouping + 5 customer limit
    OwnerWorkspace ow = createOwnerAndWorkspace("Multi Customer Overdue");
    UUID wsId = ow.workspace().id();
    UUID ownerId = ow.ownerId();
    ProductResponse item =
        inventoryService.createProduct(
            wsId, ownerId, new CreateProductRequest("Pen", "PEN-1", new BigDecimal("50.00"), 100, 5));

    List<CustomerSummaryResponse> customers = new ArrayList<>();
    for (int i = 1; i <= 6; i++) {
      customers.add(
          customerService.createCustomer(
              wsId, ownerId, new CreateCustomerRequest("Customer " + i, null)));
    }
    // Customer 1 has TWO overdue receipts (₹100 and ₹50 => customer total ₹150)
    saleService.confirmPaidSale(
        wsId,
        ownerId,
        new ConfirmSaleRequest(
            "c1-r1-" + UUID.randomUUID(),
            List.of(new ConfirmSaleLineRequest(item.id(), 2, new BigDecimal("50.00"))),
            customers.get(0).id(),
            BigDecimal.ZERO,
            LocalDate.of(2026, 12, 1)));
    saleService.confirmPaidSale(
        wsId,
        ownerId,
        new ConfirmSaleRequest(
            "c1-r2-" + UUID.randomUUID(),
            List.of(new ConfirmSaleLineRequest(item.id(), 1, new BigDecimal("50.00"))),
            customers.get(0).id(),
            BigDecimal.ZERO,
            LocalDate.of(2026, 12, 2)));
    for (int i = 1; i < 6; i++) {
      saleService.confirmPaidSale(
          wsId,
          ownerId,
          new ConfirmSaleRequest(
              "c-other-" + i + "-" + UUID.randomUUID(),
              List.of(new ConfirmSaleLineRequest(item.id(), 1, new BigDecimal("50.00"))),
              customers.get(i).id(),
              BigDecimal.ZERO,
              LocalDate.of(2026, 12, i + 2)));
    }

    AskResponse groupedRes =
        assistantService.ask(
            wsId,
            ownerId,
            new AskRequest(null, AssistantOperation.OVERDUE_CUSTOMERS, AssistantLanguage.ENGLISH));
    assertThat(groupedRes.overdueCustomers().totalOverdueCustomers()).isEqualTo(6L);
    assertThat(groupedRes.overdueCustomers().displayedOverdueCustomers()).isEqualTo(5);
    assertThat(groupedRes.overdueCustomers().totalOverdueReceipts()).isEqualTo(7L);
    assertThat(groupedRes.overdueCustomers().displayedOverdueReceipts()).isEqualTo(6);
    assertThat(groupedRes.overdueCustomers().customers().getFirst().customerId())
        .isEqualTo(customers.get(0).id());
    assertThat(groupedRes.overdueCustomers().customers().getFirst().overdueTotal())
        .isEqualByComparingTo("150.00");
    assertThat(groupedRes.overdueCustomers().customers().getFirst().receipts()).hasSize(2);
    assertThat(groupedRes.explanation()).contains("Showing 5 of 6 overdue customers");
  }

  @Test
  void httpEndpointChecksOwnershipBeforeGeminiAndReportsProviderFailure() throws Exception {
    OwnerWorkspace owA = createOwnerAndWorkspace("Isolated Store A");
    OwnerWorkspace owB = createOwnerAndWorkspace("Isolated Store B");

    // 1. Unauthenticated -> 401 and Gemini never called
    mockMvc
        .perform(
            post("/api/workspaces/" + owA.workspace().id() + "/assistant/ask")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":\"How much did we sell today?\"}"))
        .andExpect(status().isUnauthorized());
    verifyNoInteractions(geminiClassifier);

    // 2. Owner B calling Owner A's workspace -> 403 WORKSPACE_FORBIDDEN and Gemini never called
    mockMvc
        .perform(
            post("/api/workspaces/" + owA.workspace().id() + "/assistant/ask")
                .with(user(owB.principal()))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":\"How much did we sell today?\"}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("WORKSPACE_FORBIDDEN"));
    verifyNoInteractions(geminiClassifier);

    // 3. Free-text when Gemini unavailable -> 503 GEMINI_UNAVAILABLE
    when(geminiClassifier.classifyQuestion(anyString()))
        .thenThrow(
            new AssistantProviderUnavailableException(
                "Free-text AI routing is unavailable because GEMINI_API_KEY is not configured."));
    mockMvc
        .perform(
            post("/api/workspaces/" + owA.workspace().id() + "/assistant/ask")
                .with(user(owA.principal()))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":\"Aaj kitni bikri hui?\"}"))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.code").value("GEMINI_UNAVAILABLE"));

    // 4. Quick question bypasses Gemini and succeeds with 200 OK
    mockMvc
        .perform(
            post("/api/workspaces/" + owA.workspace().id() + "/assistant/ask")
                .with(user(owA.principal()))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"operation\":\"TODAY_SALES_AND_COLLECTIONS\",\"language\":\"HINGLISH\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ANSWERED"))
        .andExpect(jsonPath("$.todaySales.salesTodayAmount").value(0));

    // 5. OUTSTANDING_CUSTOMERS quick question also bypasses Gemini
    mockMvc
        .perform(
            post("/api/workspaces/" + owA.workspace().id() + "/assistant/ask")
                .with(user(owA.principal()))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"operation\":\"OUTSTANDING_CUSTOMERS\",\"language\":\"ENGLISH\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ANSWERED"))
        .andExpect(jsonPath("$.outstandingCustomers.totalOutstandingAmount").value(0));
  }

  @Test
  void dec7FixedDateOutstandingVsOverdueUndatedSettledDuplicateNamesAndWorkspaceIsolation() {
    testClock.setIstDateTime(2026, 12, 7, 12, 0);
    OwnerWorkspace ow = createOwnerAndWorkspace("Dec 7 Outstanding Store");
    OwnerWorkspace otherOw = createOwnerAndWorkspace("Other Store");
    UUID wsId = ow.workspace().id();
    UUID ownerId = ow.ownerId();

    ProductResponse notebook =
        inventoryService.createProduct(
            wsId,
            ownerId,
            new CreateProductRequest("Notebook", "NB-1", new BigDecimal("10.00"), 100, 5));

    CustomerSummaryResponse meera1 =
        customerService.createCustomer(
            wsId, ownerId, new CreateCustomerRequest("Meera Shah", "9876543210"));

    // Receipt 1: ₹120 remaining, due 6 Dec 2026 (overdue)
    SaleReceiptResponse rOverdue =
        saleService.confirmPaidSale(
            wsId,
            ownerId,
            new ConfirmSaleRequest(
                "r-overdue-" + UUID.randomUUID(),
                List.of(new ConfirmSaleLineRequest(notebook.id(), 12, new BigDecimal("10.00"))),
                meera1.id(),
                BigDecimal.ZERO,
                LocalDate.of(2026, 12, 6)));

    // Receipt 2: ₹200 remaining, due 8 Dec 2026 (not overdue)
    SaleReceiptResponse rFuture =
        saleService.confirmPaidSale(
            wsId,
            ownerId,
            new ConfirmSaleRequest(
                "r-future-" + UUID.randomUUID(),
                List.of(new ConfirmSaleLineRequest(notebook.id(), 20, new BigDecimal("10.00"))),
                meera1.id(),
                BigDecimal.ZERO,
                LocalDate.of(2026, 12, 8)));

    // Even with Gemini unavailable, OUTSTANDING_CUSTOMERS quick question returns ₹320 (₹120 overdue)
    when(geminiClassifier.classifyQuestion(anyString()))
        .thenThrow(new AssistantProviderUnavailableException("Gemini down"));

    AskResponse broadCore =
        assistantService.ask(
            wsId,
            ownerId,
            new AskRequest(null, AssistantOperation.OUTSTANDING_CUSTOMERS, AssistantLanguage.ENGLISH));
    WorkspaceOverviewResponse overviewCore = overviewService.getWorkspaceOverview(wsId, ownerId);

    assertThat(broadCore.outstandingCustomers().totalOutstandingAmount())
        .isEqualByComparingTo("320.00")
        .isEqualByComparingTo(overviewCore.outstandingNow());
    assertThat(broadCore.outstandingCustomers().totalOverdueAmount())
        .isEqualByComparingTo("120.00")
        .isEqualByComparingTo(overviewCore.overdueNow());

    AskResponse overdueCore =
        assistantService.ask(
            wsId,
            ownerId,
            new AskRequest(null, AssistantOperation.OVERDUE_CUSTOMERS, AssistantLanguage.ENGLISH));
    assertThat(overdueCore.overdueCustomers().totalOverdueAmount()).isEqualByComparingTo("120.00");
    assertThat(overdueCore.overdueCustomers().totalOverdueReceipts()).isEqualTo(1L);

    // Add undated receipt (₹50), due-today receipt (₹30 due 7 Dec), settled receipt (₹0), and duplicate customer name
    SaleReceiptResponse rUndated =
        saleService.confirmPaidSale(
            wsId,
            ownerId,
            new ConfirmSaleRequest(
                "r-undated-" + UUID.randomUUID(),
                List.of(new ConfirmSaleLineRequest(notebook.id(), 5, new BigDecimal("10.00"))),
                meera1.id(),
                BigDecimal.ZERO,
                null));
    SaleReceiptResponse rDueToday =
        saleService.confirmPaidSale(
            wsId,
            ownerId,
            new ConfirmSaleRequest(
                "r-today-" + UUID.randomUUID(),
                List.of(new ConfirmSaleLineRequest(notebook.id(), 3, new BigDecimal("10.00"))),
                meera1.id(),
                BigDecimal.ZERO,
                LocalDate.of(2026, 12, 7)));
    SaleReceiptResponse rSettled =
        saleService.confirmPaidSale(
            wsId,
            ownerId,
            new ConfirmSaleRequest(
                "r-settled-" + UUID.randomUUID(),
                List.of(new ConfirmSaleLineRequest(notebook.id(), 4, new BigDecimal("10.00"))),
                meera1.id(),
                new BigDecimal("40.00"),
                LocalDate.of(2026, 12, 6)));

    CustomerSummaryResponse meeraDuplicate =
        customerService.createCustomer(
            wsId, ownerId, new CreateCustomerRequest("Meera Shah", "9000012345"));
    saleService.confirmPaidSale(
        wsId,
        ownerId,
        new ConfirmSaleRequest(
            "r-dup-meera-" + UUID.randomUUID(),
            List.of(new ConfirmSaleLineRequest(notebook.id(), 7, new BigDecimal("10.00"))),
            meeraDuplicate.id(),
            BigDecimal.ZERO,
            LocalDate.of(2026, 12, 9)));

    // Add 5 more customers so total customers = 7 (exceeding cap of 5) while workspace totals stay exact
    for (int i = 1; i <= 5; i++) {
      CustomerSummaryResponse extra =
          customerService.createCustomer(
              wsId, ownerId, new CreateCustomerRequest("Extra " + i, null));
      saleService.confirmPaidSale(
          wsId,
          ownerId,
          new ConfirmSaleRequest(
              "r-extra-" + i + "-" + UUID.randomUUID(),
              List.of(new ConfirmSaleLineRequest(notebook.id(), 1, new BigDecimal("10.00"))),
              extra.id(),
              BigDecimal.ZERO,
              LocalDate.of(2026, 12, 10)));
    }

    AskResponse allOutstanding =
        assistantService.ask(
            wsId,
            ownerId,
            new AskRequest(null, AssistantOperation.OUTSTANDING_CUSTOMERS, AssistantLanguage.ENGLISH));
    WorkspaceOverviewResponse overviewFull = overviewService.getWorkspaceOverview(wsId, ownerId);

    // 320 + 50 + 30 + 70 + 50 = 520.00 workspace-wide, 120.00 overdue
    assertThat(allOutstanding.outstandingCustomers().totalOutstandingAmount())
        .isEqualByComparingTo("520.00")
        .isEqualByComparingTo(overviewFull.outstandingNow());
    assertThat(allOutstanding.outstandingCustomers().totalOverdueAmount())
        .isEqualByComparingTo("120.00")
        .isEqualByComparingTo(overviewFull.overdueNow());
    assertThat(allOutstanding.outstandingCustomers().totalOutstandingCustomers()).isEqualTo(7L);
    assertThat(allOutstanding.outstandingCustomers().displayedOutstandingCustomers()).isEqualTo(5);

    var meera1Group =
        allOutstanding.outstandingCustomers().customers().stream()
            .filter(g -> g.customerId().equals(meera1.id()))
            .findFirst()
            .orElseThrow();
    assertThat(meera1Group.totalOutstanding()).isEqualByComparingTo("400.00");
    assertThat(meera1Group.overdueAmount()).isEqualByComparingTo("120.00");
    assertThat(meera1Group.receipts().stream().map(r -> r.saleId()))
        .containsExactly(rOverdue.id(), rDueToday.id(), rFuture.id(), rUndated.id())
        .doesNotContain(rSettled.id());
    assertThat(
            meera1Group.receipts().stream()
                .filter(r -> r.saleId().equals(rDueToday.id()))
                .findFirst()
                .orElseThrow()
                .dueToday())
        .isTrue();
    assertThat(
            meera1Group.receipts().stream()
                .filter(r -> r.saleId().equals(rUndated.id()))
                .findFirst()
                .orElseThrow()
                .dueDate())
        .isNull();

    // Duplicate-named customer is grouped separately by ID
    assertThat(
            allOutstanding.outstandingCustomers().customers().stream()
                .filter(g -> g.customerId().equals(meeraDuplicate.id()))
                .findFirst()
                .orElseThrow()
                .totalOutstanding())
        .isEqualByComparingTo("70.00");

    // Mocked Gemini routing distinctions
    reset(geminiClassifier);
    when(geminiClassifier.classifyQuestion("Kiska paisa baaki hai?"))
        .thenReturn(
            new GeminiClassification(
                AssistantOperation.OUTSTANDING_CUSTOMERS, AssistantLanguage.HINGLISH));
    when(geminiClassifier.classifyQuestion("Who has an outstanding balance?"))
        .thenReturn(
            new GeminiClassification(
                AssistantOperation.OUTSTANDING_CUSTOMERS, AssistantLanguage.ENGLISH));
    when(geminiClassifier.classifyQuestion("Kiski payment late hai?"))
        .thenReturn(
            new GeminiClassification(
                AssistantOperation.OVERDUE_CUSTOMERS, AssistantLanguage.HINGLISH));
    when(geminiClassifier.classifyQuestion("Which payments are overdue?"))
        .thenReturn(
            new GeminiClassification(
                AssistantOperation.OVERDUE_CUSTOMERS, AssistantLanguage.ENGLISH));

    assertThat(
            assistantService
                .ask(wsId, ownerId, new AskRequest("Kiska paisa baaki hai?", null, null))
                .operation())
        .isEqualTo(AssistantOperation.OUTSTANDING_CUSTOMERS);
    assertThat(
            assistantService
                .ask(wsId, ownerId, new AskRequest("Who has an outstanding balance?", null, null))
                .operation())
        .isEqualTo(AssistantOperation.OUTSTANDING_CUSTOMERS);
    assertThat(
            assistantService
                .ask(wsId, ownerId, new AskRequest("Kiski payment late hai?", null, null))
                .operation())
        .isEqualTo(AssistantOperation.OVERDUE_CUSTOMERS);
    assertThat(
            assistantService
                .ask(wsId, ownerId, new AskRequest("Which payments are overdue?", null, null))
                .operation())
        .isEqualTo(AssistantOperation.OVERDUE_CUSTOMERS);

    // Workspace isolation: otherOw sees ₹0 and cannot query ow
    AskResponse otherRes =
        assistantService.ask(
            otherOw.workspace().id(),
            otherOw.ownerId(),
            new AskRequest(null, AssistantOperation.OUTSTANDING_CUSTOMERS, AssistantLanguage.ENGLISH));
    assertThat(otherRes.outstandingCustomers().totalOutstandingAmount())
        .isEqualByComparingTo("0.00");
  }

  @Test
  void topSellingProductsFixedClockMultipleReceiptsLaterPaymentWindowBoundariesTiesAndIsolation() {
    OwnerWorkspace ow = createOwnerAndWorkspace("Top Sellers Store");
    OwnerWorkspace emptyOw = createOwnerAndWorkspace("Empty Top Sellers Store");
    UUID wsId = ow.workspace().id();
    UUID ownerId = ow.ownerId();

    // Create well-stocked products + repeated-name product + boundary products
    ProductResponse pens =
        inventoryService.createProduct(
            wsId,
            ownerId,
            new CreateProductRequest("Ball Pen", "PEN-10", new BigDecimal("10.00"), 50, 5));
    ProductResponse notebooks =
        inventoryService.createProduct(
            wsId,
            ownerId,
            new CreateProductRequest("A5 Notebook", "NB-200", new BigDecimal("200.00"), 50, 5));
    ProductResponse duplicateNamePens =
        inventoryService.createProduct(
            wsId,
            ownerId,
            new CreateProductRequest("Ball Pen", "PEN-DUP", new BigDecimal("15.00"), 50, 5));
    ProductResponse oldEraser =
        inventoryService.createProduct(
            wsId,
            ownerId,
            new CreateProductRequest("Old Eraser", "ERA-OLD", new BigDecimal("5.00"), 50, 5));
    ProductResponse boundaryMarker =
        inventoryService.createProduct(
            wsId,
            ownerId,
            new CreateProductRequest("Boundary Marker", "MRK-DAY1", new BigDecimal("20.00"), 50, 5));
    CustomerSummaryResponse buyer =
        customerService.createCustomer(wsId, ownerId, new CreateCustomerRequest("Buyer", null));

    // Sale just outside the 7-day window (2026-11-30 23:30 IST when today = 2026-12-07)
    testClock.setIstDateTime(2026, 11, 30, 23, 30);
    saleService.confirmPaidSale(
        wsId,
        ownerId,
        new ConfirmSaleRequest(
            "out-of-window-" + UUID.randomUUID(),
            List.of(new ConfirmSaleLineRequest(oldEraser.id(), 20, new BigDecimal("5.00")))));

    // Sale on first included date (2026-12-01 00:15 IST)
    testClock.setIstDateTime(2026, 12, 1, 0, 15);
    saleService.confirmPaidSale(
        wsId,
        ownerId,
        new ConfirmSaleRequest(
            "day1-window-" + UUID.randomUUID(),
            List.of(new ConfirmSaleLineRequest(boundaryMarker.id(), 1, new BigDecimal("20.00")))));

    // Split 10 pens across two receipts (4 on Dec 3 on credit + 6 on Dec 7 paid)
    testClock.setIstDateTime(2026, 12, 3, 14, 0);
    SaleReceiptResponse penReceipt1 =
        saleService.confirmPaidSale(
            wsId,
            ownerId,
            new ConfirmSaleRequest(
                "pen-r1-" + UUID.randomUUID(),
                List.of(new ConfirmSaleLineRequest(pens.id(), 4, new BigDecimal("10.00"))),
                buyer.id(),
                BigDecimal.ZERO,
                LocalDate.of(2026, 12, 10)));

    // 3 notebooks (₹600) + 3 duplicate-name pens (₹45) on Dec 5 (tie on units = 3)
    testClock.setIstDateTime(2026, 12, 5, 11, 0);
    saleService.confirmPaidSale(
        wsId,
        ownerId,
        new ConfirmSaleRequest(
            "nb-dup-" + UUID.randomUUID(),
            List.of(
                new ConfirmSaleLineRequest(notebooks.id(), 3, new BigDecimal("200.00")),
                new ConfirmSaleLineRequest(duplicateNamePens.id(), 3, new BigDecimal("15.00")))));

    // Today = 2026-12-07: second pen receipt (6 pens) + later payment ₹40 on penReceipt1
    testClock.setIstDateTime(2026, 12, 7, 12, 0);
    saleService.confirmPaidSale(
        wsId,
        ownerId,
        new ConfirmSaleRequest(
            "pen-r2-" + UUID.randomUUID(),
            List.of(new ConfirmSaleLineRequest(pens.id(), 6, new BigDecimal("10.00")))));
    saleService.recordReceiptPayment(
        wsId,
        penReceipt1.id(),
        ownerId,
        new RecordPaymentRequest("pen-later-" + UUID.randomUUID(), new BigDecimal("40.00")));

    // Edit pen catalog price after sale -> historical sale_lines price (₹10) must be preserved
    inventoryService.updateProduct(
        wsId,
        pens.id(),
        ownerId,
        new UpdateProductRequest("Ball Pen", "PEN-10", new BigDecimal("99.00"), 5));

    // Quick question works even when Gemini is unavailable
    when(geminiClassifier.classifyQuestion(anyString()))
        .thenThrow(new AssistantProviderUnavailableException("Gemini down"));

    AskResponse topRes =
        assistantService.ask(
            wsId,
            ownerId,
            new AskRequest(null, AssistantOperation.TOP_SELLING_PRODUCTS, AssistantLanguage.ENGLISH));
    assertThat(topRes.status()).isEqualTo("ANSWERED");
    assertThat(topRes.emptyResult()).isFalse();
    assertThat(topRes.topSellingProducts().startDate()).isEqualTo(LocalDate.of(2026, 12, 1));
    assertThat(topRes.topSellingProducts().endDate()).isEqualTo(LocalDate.of(2026, 12, 7));
    assertThat(topRes.topSellingProducts().anyTies()).isTrue();
    assertThat(topRes.topSellingProducts().products()).hasSize(4);

    // #1: Ball Pen (PEN-10) -> 10 units, ₹100.00
    var first = topRes.topSellingProducts().products().get(0);
    assertThat(first.productId()).isEqualTo(pens.id());
    assertThat(first.sku()).isEqualTo("PEN-10");
    assertThat(first.unitsSold()).isEqualTo(10L);
    assertThat(first.salesValue()).isEqualByComparingTo("100.00");
    assertThat(first.rank()).isEqualTo(1);
    assertThat(first.tied()).isFalse();

    // #2 (tied at 3 units): A5 Notebook (₹600.00) before Ball Pen PEN-DUP (₹45.00)
    var second = topRes.topSellingProducts().products().get(1);
    assertThat(second.productId()).isEqualTo(notebooks.id());
    assertThat(second.unitsSold()).isEqualTo(3L);
    assertThat(second.salesValue()).isEqualByComparingTo("600.00");
    assertThat(second.rank()).isEqualTo(2);
    assertThat(second.tied()).isTrue();

    var third = topRes.topSellingProducts().products().get(2);
    assertThat(third.productId()).isEqualTo(duplicateNamePens.id());
    assertThat(third.sku()).isEqualTo("PEN-DUP");
    assertThat(third.unitsSold()).isEqualTo(3L);
    assertThat(third.salesValue()).isEqualByComparingTo("45.00");
    assertThat(third.rank()).isEqualTo(2);
    assertThat(third.tied()).isTrue();

    // #4: Boundary Marker (1 unit) included; Old Eraser excluded
    var fourth = topRes.topSellingProducts().products().get(3);
    assertThat(fourth.productId()).isEqualTo(boundaryMarker.id());
    assertThat(fourth.unitsSold()).isEqualTo(1L);

    // Empty workspace & isolation
    AskResponse emptyTop =
        assistantService.ask(
            emptyOw.workspace().id(),
            emptyOw.ownerId(),
            new AskRequest(null, AssistantOperation.TOP_SELLING_PRODUCTS, AssistantLanguage.ENGLISH));
    assertThat(emptyTop.emptyResult()).isTrue();
    assertThat(emptyTop.topSellingProducts().products()).isEmpty();

    // Mocked Gemini routing checks
    reset(geminiClassifier);
    when(geminiClassifier.classifyQuestion("Pichhle 7 din mein kaunsa product sabse zyada bika?"))
        .thenReturn(
            new GeminiClassification(
                AssistantOperation.TOP_SELLING_PRODUCTS, AssistantLanguage.HINGLISH));
    when(geminiClassifier.classifyQuestion("What sold the most this week?"))
        .thenReturn(
            new GeminiClassification(
                AssistantOperation.TOP_SELLING_PRODUCTS, AssistantLanguage.ENGLISH));
    when(geminiClassifier.classifyQuestion("What should I reorder?"))
        .thenReturn(
            new GeminiClassification(
                AssistantOperation.REORDER_STOCK_REVIEW, AssistantLanguage.ENGLISH));

    assertThat(
            assistantService
                .ask(
                    wsId,
                    ownerId,
                    new AskRequest(
                        "Pichhle 7 din mein kaunsa product sabse zyada bika?", null, null))
                .operation())
        .isEqualTo(AssistantOperation.TOP_SELLING_PRODUCTS);
    assertThat(
            assistantService
                .ask(wsId, ownerId, new AskRequest("What sold the most this week?", null, null))
                .operation())
        .isEqualTo(AssistantOperation.TOP_SELLING_PRODUCTS);
    assertThat(
            assistantService
                .ask(wsId, ownerId, new AskRequest("What should I reorder?", null, null))
                .operation())
        .isEqualTo(AssistantOperation.REORDER_STOCK_REVIEW);
  }
}
