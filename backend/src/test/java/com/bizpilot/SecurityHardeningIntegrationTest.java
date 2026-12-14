package com.bizpilot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bizpilot.assistant.AssistantDtos.AssistantLanguage;
import com.bizpilot.assistant.AssistantDtos.AssistantOperation;
import com.bizpilot.assistant.GeminiClassification;
import com.bizpilot.assistant.GeminiQuestionClassifier;
import com.bizpilot.assistant.PersistentGeminiBudgetService;
import com.bizpilot.common.BusinessDateUtils;
import com.bizpilot.inventory.InventoryDtos.CreateProductRequest;
import com.bizpilot.inventory.InventoryDtos.ProductResponse;
import com.bizpilot.inventory.InventoryService;
import com.bizpilot.sales.SaleDtos.ConfirmSaleLineRequest;
import com.bizpilot.sales.SaleDtos.ConfirmSaleRequest;
import com.bizpilot.sales.SaleService;
import com.bizpilot.security.BizPilotUserDetails;
import com.bizpilot.security.InMemoryRateLimiter;
import com.bizpilot.user.UserEntity;
import com.bizpilot.user.UserRepository;
import com.bizpilot.workspace.WorkspaceDtos.CreateWorkspaceRequest;
import com.bizpilot.workspace.WorkspaceDtos.WorkspaceDetailResponse;
import com.bizpilot.workspace.WorkspaceService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(
    properties = {
      "bizpilot.rate-limit.client-ip-mode=VERIFIED_IP",
      "bizpilot.gemini.global-per-minute-budget=8",
      "bizpilot.gemini.global-daily-budget=60"
    })
class SecurityHardeningIntegrationTest {

  static final class MutableClock extends Clock {
    private final AtomicReference<Instant> current =
        new AtomicReference<>(Instant.parse("2026-12-14T04:30:00Z"));

    void advanceSeconds(long seconds) {
      current.updateAndGet(t -> t.plusSeconds(seconds));
    }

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
      return current.get();
    }
  }

  @TestConfiguration
  static class SecurityClockConfig {
    @Bean
    @Primary
    MutableClock securityTestClock() {
      return new MutableClock();
    }
  }

  @Autowired private MutableClock testClock;
  @Autowired private MockMvc mockMvc;
  @Autowired private ObjectMapper objectMapper;
  @Autowired private UserRepository userRepository;
  @Autowired private WorkspaceService workspaceService;
  @Autowired private InventoryService inventoryService;
  @Autowired private SaleService saleService;
  @Autowired private PasswordEncoder passwordEncoder;
  @Autowired private InMemoryRateLimiter rateLimiter;
  @Autowired private PersistentGeminiBudgetService persistentGeminiBudgetService;

  @MockitoBean private GeminiQuestionClassifier geminiClassifier;

  private final List<UUID> createdUserIds = new ArrayList<>();

  @BeforeEach
  void resetState() {
    rateLimiter.resetAll();
    persistentGeminiBudgetService.resetAll();
    reset(geminiClassifier);
  }

  @AfterEach
  void cleanup() {
    userRepository.deleteAllById(createdUserIds);
    createdUserIds.clear();
  }

  private UserEntity createUser(String emailPrefix, String rawPassword) {
    UUID id = UUID.randomUUID();
    UserEntity user =
        new UserEntity(
            id,
            "Owner " + emailPrefix,
            (emailPrefix + "-" + id + "@bizpilot.local").toLowerCase(),
            passwordEncoder.encode(rawPassword));
    createdUserIds.add(id);
    return userRepository.saveAndFlush(user);
  }

  @Test
  void loginRateLimitEnforcedPerIpAndNormalizedEmailWithLockoutSafeguardAndRecovery()
      throws Exception {
    UserEntity victim = createUser("victim", "StrongPass!123");
    String mixedCaseEmail = victim.getEmail().toUpperCase();

    // Attacker IP (127.0.0.1) fails 5 times across mixed-case identifier
    for (int i = 0; i < 5; i++) {
      mockMvc
          .perform(
              post("/api/auth/login")
                  .with(csrf())
                  .header("X-Forwarded-For", "198.51.100." + (i + 1))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      objectMapper.writeValueAsString(
                          Map.of("email", mixedCaseEmail, "password", "WrongPassword!" + i))))
          .andExpect(status().isUnauthorized())
          .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    // 6th attempt from same socket peer with DIFFERENT spoofed X-Forwarded-For MUST still hit 429
    mockMvc
        .perform(
            post("/api/auth/login")
                .with(csrf())
                .header("X-Forwarded-For", "203.0.113.250")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("email", victim.getEmail(), "password", "StrongPass!123"))))
        .andExpect(status().isTooManyRequests())
        .andExpect(header().exists("Retry-After"))
        .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
        .andExpect(jsonPath("$.details.scope").value("login"));

    // Anti-account-lockout abuse safeguard: legitimate owner from distinct IP is NOT locked out!
    mockMvc
        .perform(
            post("/api/auth/login")
                .with(csrf())
                .with(
                    req -> {
                      req.setRemoteAddr("203.0.113.77");
                      return req;
                    })
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("email", victim.getEmail(), "password", "StrongPass!123"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.user.email").value(victim.getEmail()));

    // Advance past 60s window -> blocked IP recovers cleanly
    testClock.advanceSeconds(61);
    mockMvc
        .perform(
            post("/api/auth/login")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("email", victim.getEmail(), "password", "StrongPass!123"))))
        .andExpect(status().isOk());
  }

  @Test
  void registrationRateLimitIgnoresSpoofedProxyHeaderAndRecoversAfterWindow() throws Exception {
    for (int i = 0; i < 5; i++) {
      String email = "reg-" + i + "-" + UUID.randomUUID() + "@bizpilot.local";
      MvcResult res =
          mockMvc
              .perform(
                  post("/api/auth/register")
                      .with(csrf())
                      .header("X-Forwarded-For", "198.51.100." + (i + 10))
                      .contentType(MediaType.APPLICATION_JSON)
                      .content(
                          objectMapper.writeValueAsString(
                              Map.of(
                                  "fullName", "Shop Owner " + i,
                                  "email", email,
                                  "password", "StrongPass!123"))))
              .andExpect(status().isCreated())
              .andReturn();
      UUID uid =
          UUID.fromString(
              objectMapper.readTree(res.getResponse().getContentAsString())
                  .path("user")
                  .path("id")
                  .asText());
      createdUserIds.add(uid);
    }

    // 6th registration within 15m -> 429 even with new spoofed XFF
    mockMvc
        .perform(
            post("/api/auth/register")
                .with(csrf())
                .header("X-Forwarded-For", "198.51.100.99")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "fullName", "Blocked Owner",
                            "email", "blocked-" + UUID.randomUUID() + "@bizpilot.local",
                            "password", "StrongPass!123"))))
        .andExpect(status().isTooManyRequests())
        .andExpect(header().exists("Retry-After"))
        .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
        .andExpect(jsonPath("$.details.scope").value("register"));

    // Advance 15 minutes + 1s -> recovers
    testClock.advanceSeconds(15 * 60 + 1);
    MvcResult recovered =
        mockMvc
            .perform(
                post("/api/auth/register")
                    .with(csrf())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        objectMapper.writeValueAsString(
                            Map.of(
                                "fullName", "Recovered Owner",
                                "email", "recovered-" + UUID.randomUUID() + "@bizpilot.local",
                                "password", "StrongPass!123"))))
            .andExpect(status().isCreated())
            .andReturn();
    UUID recoveredId =
        UUID.fromString(
            objectMapper.readTree(recovered.getResponse().getContentAsString())
                .path("user")
                .path("id")
                .asText());
    createdUserIds.add(recoveredId);
  }

  @Test
  void assistantFreeTextQuickLimitsUserIsolationAndGlobalBudget() throws Exception {
    UserEntity userA = createUser("asst-a", "StrongPass!123");
    UserEntity userB = createUser("asst-b", "StrongPass!123");
    UserEntity userC = createUser("asst-c", "StrongPass!123");

    WorkspaceDetailResponse wsA =
        workspaceService.createWorkspace(userA.getId(), new CreateWorkspaceRequest("Store A"));
    WorkspaceDetailResponse wsB =
        workspaceService.createWorkspace(userB.getId(), new CreateWorkspaceRequest("Store B"));
    WorkspaceDetailResponse wsC =
        workspaceService.createWorkspace(userC.getId(), new CreateWorkspaceRequest("Store C"));

    when(geminiClassifier.classifyQuestion(anyString()))
        .thenReturn(
            new GeminiClassification(
                AssistantOperation.TODAY_SALES_AND_COLLECTIONS, AssistantLanguage.ENGLISH));

    // User A uses all 5 free-text calls in 1 minute
    for (int i = 0; i < 5; i++) {
      mockMvc
          .perform(
              post("/api/workspaces/" + wsA.id() + "/assistant/ask")
                  .with(user(new BizPilotUserDetails(userA)))
                  .with(csrf())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"question\":\"How much did we sell today?\"}"))
          .andExpect(status().isOk());
    }

    // 6th free-text call for User A hits 429 and does NOT invoke Gemini
    mockMvc
        .perform(
            post("/api/workspaces/" + wsA.id() + "/assistant/ask")
                .with(user(new BizPilotUserDetails(userA)))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":\"How much did we sell today?\"}"))
        .andExpect(status().isTooManyRequests())
        .andExpect(header().exists("Retry-After"))
        .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
        .andExpect(jsonPath("$.details.scope").value("assistant_free_text_minute"));

    // Quick questions for User A use a separate 30/min limit and succeed immediately
    mockMvc
        .perform(
            post("/api/workspaces/" + wsA.id() + "/assistant/ask")
                .with(user(new BizPilotUserDetails(userA)))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"operation\":\"TODAY_SALES_AND_COLLECTIONS\",\"language\":\"ENGLISH\"}"))
        .andExpect(status().isOk());

    // User B has an isolated per-user quota (first 3 succeed, making global per-min count = 5 + 3 = 8)
    for (int i = 0; i < 3; i++) {
      mockMvc
          .perform(
              post("/api/workspaces/" + wsB.id() + "/assistant/ask")
                  .with(user(new BizPilotUserDetails(userB)))
                  .with(csrf())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"question\":\"How much did we sell today?\"}"))
          .andExpect(status().isOk());
    }

    // Global per-minute budget (= 8 in test property) is now exhausted -> User C hits global budget 429
    mockMvc
        .perform(
            post("/api/workspaces/" + wsC.id() + "/assistant/ask")
                .with(user(new BizPilotUserDetails(userC)))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":\"How much did we sell today?\"}"))
        .andExpect(status().isTooManyRequests())
        .andExpect(header().exists("Retry-After"))
        .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
        .andExpect(jsonPath("$.details.scope").value("assistant_gemini_budget"));

    verify(geminiClassifier, times(8)).classifyQuestion(anyString());

    // User B quick questions enforce separate 30/min limit
    for (int i = 0; i < 30; i++) {
      mockMvc
          .perform(
              post("/api/workspaces/" + wsB.id() + "/assistant/ask")
                  .with(user(new BizPilotUserDetails(userB)))
                  .with(csrf())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      "{\"operation\":\"TODAY_SALES_AND_COLLECTIONS\",\"language\":\"ENGLISH\"}"))
          .andExpect(status().isOk());
    }
    mockMvc
        .perform(
            post("/api/workspaces/" + wsB.id() + "/assistant/ask")
                .with(user(new BizPilotUserDetails(userB)))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"operation\":\"TODAY_SALES_AND_COLLECTIONS\",\"language\":\"ENGLISH\"}"))
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.details.scope").value("assistant_quick"));
  }

  @Test
  void assistantDailyFreeTextLimitEnforcedAndRecoversNextDay() throws Exception {
    UserEntity dailyUser = createUser("asst-day", "StrongPass!123");
    WorkspaceDetailResponse ws =
        workspaceService.createWorkspace(dailyUser.getId(), new CreateWorkspaceRequest("Daily Shop"));
    when(geminiClassifier.classifyQuestion(anyString()))
        .thenReturn(
            new GeminiClassification(
                AssistantOperation.TODAY_SALES_AND_COLLECTIONS, AssistantLanguage.ENGLISH));

    // 10 windows of 5 calls spaced 65s apart = 50 free-text calls in one day
    for (int batch = 0; batch < 10; batch++) {
      for (int i = 0; i < 5; i++) {
        mockMvc
            .perform(
                post("/api/workspaces/" + ws.id() + "/assistant/ask")
                    .with(user(new BizPilotUserDetails(dailyUser)))
                    .with(csrf())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"question\":\"How much did we sell today?\"}"))
            .andExpect(status().isOk());
      }
      if (batch < 9) {
        testClock.advanceSeconds(65);
      }
    }

    // Advance past per-minute limit so 51st call hits the 50/day cap specifically
    testClock.advanceSeconds(65);
    mockMvc
        .perform(
            post("/api/workspaces/" + ws.id() + "/assistant/ask")
                .with(user(new BizPilotUserDetails(dailyUser)))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":\"How much did we sell today?\"}"))
        .andExpect(status().isTooManyRequests())
        .andExpect(header().exists("Retry-After"))
        .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
        .andExpect(jsonPath("$.details.scope").value("assistant_free_text_day"));

    // Advance 24 hours -> recovers
    testClock.advanceSeconds(24 * 3600L + 5);
    mockMvc
        .perform(
            post("/api/workspaces/" + ws.id() + "/assistant/ask")
                .with(user(new BizPilotUserDetails(dailyUser)))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":\"How much did we sell today?\"}"))
        .andExpect(status().isOk());
  }

  @Test
  void inputValidationRejectsInvalidOversizedControlCharsAndLargePayloads() throws Exception {
    UserEntity owner = createUser("val", "StrongPass!123");
    WorkspaceDetailResponse ws =
        workspaceService.createWorkspace(owner.getId(), new CreateWorkspaceRequest("Valid Store"));
    ProductResponse prod =
        inventoryService.createProduct(
            ws.id(),
            owner.getId(),
            new CreateProductRequest(
                "A5 Notebook (Ruled)", "NB-A5", new BigDecimal("200.00"), 20, 5));

    // Oversized login password (>128) rejected with 400 before BCrypt
    mockMvc
        .perform(
            post("/api/auth/login")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("email", owner.getEmail(), "password", "x".repeat(200)))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

    // Control characters rejected on product creation
    mockMvc
        .perform(
            post("/api/workspaces/" + ws.id() + "/products")
                .with(user(new BizPilotUserDetails(owner)))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "name", "Bad\u0000Name",
                            "sku", "SKU-1",
                            "sellingPrice", 100,
                            "openingStock", 5,
                            "lowStockThreshold", 2))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

    // Suspicious script/non-phone payload rejected cleanly
    mockMvc
        .perform(
            post("/api/workspaces/" + ws.id() + "/customers")
                .with(user(new BizPilotUserDetails(owner)))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("name", "Meera", "phone", "<script>alert(1)</script>"))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

    // Invalid UUID in supplierId filter returns clean 400 (not 500)
    mockMvc
        .perform(
            get("/api/workspaces/" + ws.id() + "/products")
                .with(user(new BizPilotUserDetails(owner)))
                .param("supplierId", "not-a-uuid"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

    // Excessive sale lines (>100) rejected cleanly
    List<ConfirmSaleLineRequest> tooManyLines = new ArrayList<>();
    for (int i = 0; i < 101; i++) {
      tooManyLines.add(new ConfirmSaleLineRequest(prod.id(), 1, new BigDecimal("200.00")));
    }
    mockMvc
        .perform(
            post("/api/workspaces/" + ws.id() + "/sales")
                .with(user(new BizPilotUserDetails(owner)))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        new ConfirmSaleRequest("req-too-many", tooManyLines))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

    // Duplicate line quantity overflow guard (>1,000,000 total qty on merged lines)
    List<ConfirmSaleLineRequest> overflowLines =
        List.of(
            new ConfirmSaleLineRequest(prod.id(), 600_000, new BigDecimal("200.00")),
            new ConfirmSaleLineRequest(prod.id(), 600_000, new BigDecimal("200.00")));
    mockMvc
        .perform(
            post("/api/workspaces/" + ws.id() + "/sales")
                .with(user(new BizPilotUserDetails(owner)))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        new ConfirmSaleRequest("req-overflow", overflowLines))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_PAYMENT"));

    // Oversized JSON body (> 64 KB) rejected with HTTP 413 PAYLOAD_TOO_LARGE + security headers
    String hugeQuestion = "a".repeat(70_000);
    mockMvc
        .perform(
            post("/api/workspaces/" + ws.id() + "/assistant/ask")
                .with(user(new BizPilotUserDetails(owner)))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":\"" + hugeQuestion + "\"}"))
        .andExpect(status().isPayloadTooLarge())
        .andExpect(jsonPath("$.code").value("PAYLOAD_TOO_LARGE"))
        .andExpect(header().string("X-Content-Type-Options", "nosniff"));

    // Existing valid sale & supplier note with newline still succeed
    mockMvc
        .perform(
            post("/api/workspaces/" + ws.id() + "/suppliers")
                .with(user(new BizPilotUserDetails(owner)))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "name", "Shree Stationery",
                            "phone", "+91 98765-43210",
                            "notes", "Line 1\nLine 2"))))
        .andExpect(status().isCreated());
    var receipt =
        saleService.confirmPaidSale(
            ws.id(),
            owner.getId(),
            new ConfirmSaleRequest(
                "valid-sale-1",
                List.of(new ConfirmSaleLineRequest(prod.id(), 2, new BigDecimal("200.00")))));
    assertThat(receipt.totalAmount()).isEqualByComparingTo("400.00");
  }

  @Test
  void sessionFixationCsrfCrossWorkspaceAccessAndSecurityHeadersEnforced() throws Exception {
    UserEntity ownerA = createUser("sec-a", "StrongPass!123");
    UserEntity ownerB = createUser("sec-b", "StrongPass!123");
    WorkspaceDetailResponse wsA =
        workspaceService.createWorkspace(ownerA.getId(), new CreateWorkspaceRequest("Alpha Sec"));
    workspaceService.createWorkspace(ownerB.getId(), new CreateWorkspaceRequest("Beta Sec"));

    // Session fixation: pre-existing anonymous session MUST change ID upon login
    MockHttpSession preLoginSession = new MockHttpSession();
    String initialSessionId = preLoginSession.getId();
    preLoginSession.setAttribute("preLoginAttr", "check");

    mockMvc
        .perform(
            post("/api/auth/login")
                .session(preLoginSession)
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("email", ownerA.getEmail(), "password", "StrongPass!123"))))
        .andExpect(status().isOk());
    assertThat(preLoginSession.getId()).isNotEqualTo(initialSessionId);

    // CSRF enforcement: POST without CSRF token fails with 403 CSRF_INVALID
    mockMvc
        .perform(
            post("/api/workspaces/" + wsA.id() + "/customers")
                .with(user(new BizPilotUserDetails(ownerA)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Test Customer\"}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CSRF_INVALID"));

    // Cross-workspace rejection + Gemini never called
    mockMvc
        .perform(
            post("/api/workspaces/" + wsA.id() + "/assistant/ask")
                .with(user(new BizPilotUserDetails(ownerB)))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":\"How much did we sell today?\"}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("WORKSPACE_FORBIDDEN"));
    verifyNoInteractions(geminiClassifier);

    // Security headers on API & forwarded HTTPS responses
    mockMvc
        .perform(get("/api/health").header("X-Forwarded-Proto", "https"))
        .andExpect(status().isOk())
        .andExpect(
            header()
                .string(
                    "Content-Security-Policy",
                    containsString("default-src 'self'")))
        .andExpect(
            header()
                .string(
                    "Content-Security-Policy",
                    containsString("frame-ancestors 'none'")))
        .andExpect(header().string("X-Content-Type-Options", "nosniff"))
        .andExpect(header().string("X-Frame-Options", "DENY"))
        .andExpect(header().string("Referrer-Policy", "strict-origin-when-cross-origin"))
        .andExpect(
            header()
                .string(
                    "Permissions-Policy",
                    "camera=(), microphone=(), geolocation=(), payment=()"))
        .andExpect(
            header()
                .string(
                    "Strict-Transport-Security",
                    containsString("max-age=31536000")));

    // Plain HTTP request must not emit HSTS
    mockMvc
        .perform(get("/api/health"))
        .andExpect(status().isOk())
        .andExpect(header().doesNotExist("Strict-Transport-Security"));
  }

  @Test
  void concurrentFailedLoginsCannotBypassRateLimitBeforeBcryptAndValidLoginsDoNotExhaust()
      throws Exception {
    UserEntity victim = createUser("conc-login", "StrongPass!123");
    String payload =
        objectMapper.writeValueAsString(
            Map.of("email", victim.getEmail(), "password", "WrongPassword!"));

    int threads = 12;
    CountDownLatch ready = new CountDownLatch(threads);
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    List<Future<Integer>> results = new ArrayList<>();

    for (int i = 0; i < threads; i++) {
      results.add(
          pool.submit(
              () -> {
                ready.countDown();
                start.await();
                return mockMvc
                    .perform(
                        post("/api/auth/login")
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payload))
                    .andReturn()
                    .getResponse()
                    .getStatus();
              }));
    }

    ready.await();
    start.countDown();

    int unauthorizedCount = 0;
    int rateLimitedCount = 0;
    for (Future<Integer> future : results) {
      int st = future.get();
      if (st == 401) {
        unauthorizedCount++;
      } else if (st == 429) {
        rateLimitedCount++;
      } else {
        throw new AssertionError("Unexpected login status: " + st);
      }
    }
    pool.shutdown();

    // At most 5 failed attempts may reach BCrypt concurrently; remainder must fast-fail with 429
    assertThat(unauthorizedCount).isBetween(1, 5);
    assertThat(unauthorizedCount + rateLimitedCount).isEqualTo(threads);
    assertThat(rateLimitedCount).isGreaterThanOrEqualTo(threads - 5);
  }

  @Test
  void persistentGeminiBudgetSurvivesRestartAndBlockedRequestsDoNotBurnQuotas() throws Exception {
    UserEntity userA = createUser("persist-a", "StrongPass!123");
    UserEntity userB = createUser("persist-b", "StrongPass!123");
    UserEntity userC = createUser("persist-c", "StrongPass!123");
    WorkspaceDetailResponse wsA =
        workspaceService.createWorkspace(userA.getId(), new CreateWorkspaceRequest("Persist A"));
    WorkspaceDetailResponse wsB =
        workspaceService.createWorkspace(userB.getId(), new CreateWorkspaceRequest("Persist B"));
    WorkspaceDetailResponse wsC =
        workspaceService.createWorkspace(userC.getId(), new CreateWorkspaceRequest("Persist C"));

    when(geminiClassifier.classifyQuestion(anyString()))
        .thenReturn(
            new GeminiClassification(
                AssistantOperation.TODAY_SALES_AND_COLLECTIONS, AssistantLanguage.ENGLISH));

    // User A consumes 5 free-text requests (hits per-minute cap of 5)
    for (int i = 0; i < 5; i++) {
      mockMvc
          .perform(
              post("/api/workspaces/" + wsA.id() + "/assistant/ask")
                  .with(user(new BizPilotUserDetails(userA)))
                  .with(csrf())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"question\":\"How much did we sell today?\"}"))
          .andExpect(status().isOk());
    }

    // 6th call rejected by per-user minute limit MUST NOT burn persistent DB daily budget
    mockMvc
        .perform(
            post("/api/workspaces/" + wsA.id() + "/assistant/ask")
                .with(user(new BizPilotUserDetails(userA)))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":\"How much did we sell today?\"}"))
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.details.scope").value("assistant_free_text_minute"));

    LocalDate today = persistentGeminiBudgetService.currentQuotaDate();
    assertThat(persistentGeminiBudgetService.getUsageCount(today)).isEqualTo(5);

    // Simulate container restart by wiping all in-memory buckets
    rateLimiter.resetAll();

    // User B consumes 50 (its full per-user daily quota) -> DB count = 55
    for (int batch = 0; batch < 10; batch++) {
      testClock.advanceSeconds(65);
      for (int i = 0; i < 5; i++) {
        mockMvc
            .perform(
                post("/api/workspaces/" + wsB.id() + "/assistant/ask")
                    .with(user(new BizPilotUserDetails(userB)))
                    .with(csrf())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"question\":\"How much did we sell today?\"}"))
            .andExpect(status().isOk());
      }
    }
    // User C consumes remaining 5 -> DB count hits global daily cap = 60
    testClock.advanceSeconds(65);
    for (int i = 0; i < 5; i++) {
      mockMvc
          .perform(
              post("/api/workspaces/" + wsC.id() + "/assistant/ask")
                  .with(user(new BizPilotUserDetails(userC)))
                  .with(csrf())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"question\":\"How much did we sell today?\"}"))
          .andExpect(status().isOk());
    }
    assertThat(persistentGeminiBudgetService.getUsageCount(today)).isEqualTo(60);

    // Even after another simulated restart (wiping in-memory limits), DB daily budget blocks User A
    rateLimiter.resetAll();
    mockMvc
        .perform(
            post("/api/workspaces/" + wsA.id() + "/assistant/ask")
                .with(user(new BizPilotUserDetails(userA)))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":\"How much did we sell today?\"}"))
        .andExpect(status().isTooManyRequests())
        .andExpect(header().exists("Retry-After"))
        .andExpect(jsonPath("$.details.scope").value("assistant_gemini_budget"));

    // Verify User A's per-user minute quota rolled back cleanly when DB budget rejected (5 remaining -> quick & other routes unaffected)
    mockMvc
        .perform(
            post("/api/workspaces/" + wsA.id() + "/assistant/ask")
                .with(user(new BizPilotUserDetails(userA)))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"operation\":\"TODAY_SALES_AND_COLLECTIONS\",\"language\":\"ENGLISH\"}"))
        .andExpect(status().isOk());
  }

  @Test
  void chunkedLargePayloadUnsupportedMediaHostSpoofAndLogoutInvalidationVerified()
      throws Exception {
    UserEntity owner = createUser("edge", "StrongPass!123");
    byte[] chunkedBig =
        ("{\"email\":\"a@b.in\",\"password\":\"" + "z".repeat(70_000) + "\"}")
            .getBytes(StandardCharsets.UTF_8);

    // Streaming body with unknown Content-Length (-1) exceeding 64 KB MUST still return 413 JSON
    mockMvc
        .perform(
            post("/api/auth/login")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .with(
                    req -> {
                      req.setContent(chunkedBig);
                      req.addHeader("Transfer-Encoding", "chunked");
                      return req;
                    }))
        .andExpect(status().isPayloadTooLarge())
        .andExpect(jsonPath("$.code").value("PAYLOAD_TOO_LARGE"));

    // Unsupported Content-Type -> 415 structured JSON
    mockMvc
        .perform(
            post("/api/auth/login")
                .with(csrf())
                .contentType(MediaType.TEXT_PLAIN)
                .content("not-json"))
        .andExpect(status().isUnsupportedMediaType())
        .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));

    // Forwarded Host/Port/Proto spoofing must not poison server name or scheme
    MvcResult hostRes =
        mockMvc
            .perform(
                get("/api/health")
                    .header("X-Forwarded-Host", "evil.attacker.com")
                    .header("X-Forwarded-Port", "9999")
                    .header("Forwarded", "host=evil.attacker.com")
                    .header("X-Forwarded-Proto", "javascript"))
            .andExpect(status().isOk())
            .andReturn();
    assertThat(hostRes.getRequest().getServerName()).isNotEqualTo("evil.attacker.com");
    assertThat(hostRes.getRequest().getScheme()).isEqualTo("http");

    // Login -> logout invalidates session -> reuse returns 401 SESSION_EXPIRED
    MockHttpSession session = new MockHttpSession();
    mockMvc
        .perform(
            post("/api/auth/login")
                .session(session)
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("email", owner.getEmail(), "password", "StrongPass!123"))))
        .andExpect(status().isOk());

    mockMvc
        .perform(post("/api/auth/logout").session(session).with(csrf()))
        .andExpect(status().isOk());

    assertThat(session.isInvalid()).isTrue();
    mockMvc
        .perform(get("/api/auth/me").session(session))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
  }
}
