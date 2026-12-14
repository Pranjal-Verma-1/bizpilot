package com.bizpilot.assistant;

import com.bizpilot.assistant.AssistantDtos.AskRequest;
import com.bizpilot.assistant.AssistantDtos.AskResponse;
import com.bizpilot.assistant.AssistantDtos.AssistantLanguage;
import com.bizpilot.assistant.AssistantDtos.AssistantOperation;
import com.bizpilot.assistant.AssistantDtos.OutstandingCustomerGroup;
import com.bizpilot.assistant.AssistantDtos.OutstandingCustomerReceipt;
import com.bizpilot.assistant.AssistantDtos.OutstandingCustomersData;
import com.bizpilot.assistant.AssistantDtos.OverdueCustomerGroup;
import com.bizpilot.assistant.AssistantDtos.OverdueCustomerReceipt;
import com.bizpilot.assistant.AssistantDtos.OverdueCustomersData;
import com.bizpilot.assistant.AssistantDtos.ReorderProductItem;
import com.bizpilot.assistant.AssistantDtos.ReorderReviewData;
import com.bizpilot.assistant.AssistantDtos.SupportedQuestionExample;
import com.bizpilot.assistant.AssistantDtos.TodaySalesData;
import com.bizpilot.assistant.AssistantDtos.TopSellingProductItem;
import com.bizpilot.assistant.AssistantDtos.TopSellingProductsData;
import com.bizpilot.common.BusinessDateUtils;
import com.bizpilot.customers.CustomerEntity;
import com.bizpilot.customers.CustomerRepository;
import com.bizpilot.inventory.InventoryDtos.ProductStatus;
import com.bizpilot.inventory.InventoryService;
import com.bizpilot.inventory.ProductEntity;
import com.bizpilot.inventory.ProductRepository;
import com.bizpilot.overview.OverviewDtos.WorkspaceOverviewResponse;
import com.bizpilot.overview.OverviewService;
import com.bizpilot.sales.SaleEntity;
import com.bizpilot.sales.SaleLineRepository;
import com.bizpilot.sales.SaleLineRepository.ProductSalesAggregate;
import com.bizpilot.sales.SaleLineRepository.ProductUnitsSoldAggregate;
import com.bizpilot.sales.SaleRepository;
import com.bizpilot.security.InMemoryRateLimiter;
import com.bizpilot.security.InMemoryRateLimiter.GroupConsumeResult;
import com.bizpilot.security.InMemoryRateLimiter.RateLimitDecision;
import com.bizpilot.security.InMemoryRateLimiter.RateLimitRule;
import com.bizpilot.security.RateLimitExceededException;
import com.bizpilot.security.RateLimitProperties;
import com.bizpilot.suppliers.SupplierEntity;
import com.bizpilot.suppliers.SupplierRepository;
import com.bizpilot.workspace.WorkspaceEntity;
import com.bizpilot.workspace.WorkspaceService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class AssistantService {

  private static final Duration ONE_MINUTE = Duration.ofMinutes(1);
  private static final Duration ONE_DAY = Duration.ofHours(24);

  private static final int MAX_REORDER_ITEMS = 5;
  private static final int MAX_OVERDUE_CUSTOMERS = 5;
  private static final int MAX_RECEIPTS_PER_CUSTOMER = 5;
  private static final DateTimeFormatter DISPLAY_DATE_FMT =
      DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

  public static final List<SupportedQuestionExample> SUPPORTED_EXAMPLES =
      List.of(
          new SupportedQuestionExample(
              AssistantOperation.TODAY_SALES_AND_COLLECTIONS,
              "Aaj kitni bikri hui aur kitna paisa mila?",
              "How much did we sell today and how much payment did we receive?"),
          new SupportedQuestionExample(
              AssistantOperation.REORDER_STOCK_REVIEW,
              "Kaunse products reorder ke liye review karun?",
              "Which products should I review for reorder?"),
          new SupportedQuestionExample(
              AssistantOperation.OVERDUE_CUSTOMERS,
              "Kin customers ka paisa overdue hai?",
              "Which customers have overdue payments?"),
          new SupportedQuestionExample(
              AssistantOperation.OUTSTANDING_CUSTOMERS,
              "Kiska paisa baaki hai?",
              "Who still owes me money?"),
          new SupportedQuestionExample(
              AssistantOperation.TOP_SELLING_PRODUCTS,
              "Pichhle 7 din mein kaunsa product sabse zyada bika?",
              "Which products sold the most?"));

  private final WorkspaceService workspaceService;
  private final OverviewService overviewService;
  private final ProductRepository productRepository;
  private final SaleLineRepository saleLineRepository;
  private final SaleRepository saleRepository;
  private final CustomerRepository customerRepository;
  private final SupplierRepository supplierRepository;
  private final GeminiQuestionClassifier geminiClassifier;
  private final InMemoryRateLimiter rateLimiter;
  private final RateLimitProperties rateLimitProperties;
  private final PersistentGeminiBudgetService persistentGeminiBudgetService;
  private final int geminiGlobalPerMinuteBudget;
  private final int geminiGlobalDailyBudget;
  private final TransactionTemplate readOnlyTemplate;
  private final Clock clock;

  public AssistantService(
      WorkspaceService workspaceService,
      OverviewService overviewService,
      ProductRepository productRepository,
      SaleLineRepository saleLineRepository,
      SaleRepository saleRepository,
      CustomerRepository customerRepository,
      SupplierRepository supplierRepository,
      GeminiQuestionClassifier geminiClassifier,
      InMemoryRateLimiter rateLimiter,
      RateLimitProperties rateLimitProperties,
      PersistentGeminiBudgetService persistentGeminiBudgetService,
      @Value("${bizpilot.gemini.global-per-minute-budget:30}") int geminiGlobalPerMinuteBudget,
      @Value("${bizpilot.gemini.global-daily-budget:500}") int geminiGlobalDailyBudget,
      PlatformTransactionManager transactionManager,
      Clock clock) {
    this.workspaceService = workspaceService;
    this.overviewService = overviewService;
    this.productRepository = productRepository;
    this.saleLineRepository = saleLineRepository;
    this.saleRepository = saleRepository;
    this.customerRepository = customerRepository;
    this.supplierRepository = supplierRepository;
    this.geminiClassifier = geminiClassifier;
    this.rateLimiter = rateLimiter;
    this.rateLimitProperties = rateLimitProperties;
    this.persistentGeminiBudgetService = persistentGeminiBudgetService;
    this.geminiGlobalPerMinuteBudget = Math.max(1, geminiGlobalPerMinuteBudget);
    this.geminiGlobalDailyBudget = Math.max(1, geminiGlobalDailyBudget);
    this.readOnlyTemplate = new TransactionTemplate(transactionManager);
    this.readOnlyTemplate.setReadOnly(true);
    this.clock = clock;
  }

  public AskResponse ask(UUID workspaceId, UUID requesterId, AskRequest request) {
    // Verify workspace ownership BEFORE rate-limiting AI calls, calling Gemini, or querying business records.
    WorkspaceEntity workspace = workspaceService.requireOwnedWorkspace(workspaceId, requesterId);
    UUID scopedWorkspaceId = workspace.getId();

    AssistantOperation operation;
    AssistantLanguage language;
    RateLimitProperties.AssistantLimits limits = rateLimitProperties.getAssistant();

    if (request.operation() != null && request.operation() != AssistantOperation.UNSUPPORTED) {
      // Quick question buttons run directly through the backend operation without requiring Gemini.
      RateLimitDecision quickDecision =
          rateLimiter.tryConsume(
              "assistant:quick:" + requesterId,
              limits.getQuickQuestionsPerUserPerMinute(),
              ONE_MINUTE);
      if (!quickDecision.allowed()) {
        throw new RateLimitExceededException(
            quickDecision.retryAfterSeconds(),
            "assistant_quick",
            "Too many quick questions. Please wait "
                + quickDecision.retryAfterSeconds()
                + " seconds before trying again.");
      }
      operation = request.operation();
      language = request.language() != null ? request.language() : AssistantLanguage.HINGLISH;
    } else {
      String question = request.question() == null ? "" : request.question().trim();
      if (question.isEmpty()) {
        throw new InvalidAssistantRequestException(
            "Enter a question or select one of the quick questions.");
      }

      enforceFreeTextAndGlobalBudget(requesterId, limits);

      GeminiClassification classification = geminiClassifier.classifyQuestion(question);
      if (classification == null
          || classification.operation() == null
          || classification.language() == null) {
        throw new AssistantProviderUnavailableException(
            "Gemini returned an invalid routing response. Use the quick questions below.");
      }
      operation = classification.operation();
      language = classification.language();
    }

    if (operation == AssistantOperation.UNSUPPORTED) {
      return buildUnsupportedResponse(language);
    }

    return readOnlyTemplate.execute(
        status -> {
          status.setRollbackOnly();
          return switch (operation) {
            case TODAY_SALES_AND_COLLECTIONS ->
                answerTodaySales(scopedWorkspaceId, requesterId, language);
            case REORDER_STOCK_REVIEW -> answerReorderReview(scopedWorkspaceId, language);
            case OVERDUE_CUSTOMERS -> answerOverdueCustomers(scopedWorkspaceId, language);
            case OUTSTANDING_CUSTOMERS -> answerOutstandingCustomers(scopedWorkspaceId, language);
            case TOP_SELLING_PRODUCTS -> answerTopSellingProducts(scopedWorkspaceId, language);
            case UNSUPPORTED -> buildUnsupportedResponse(language);
          };
        });
  }

  private void enforceFreeTextAndGlobalBudget(
      UUID requesterId, RateLimitProperties.AssistantLimits limits) {
    String userMinKey = "assistant:gemini:user-min:" + requesterId;
    String userDayKey = "assistant:gemini:user-day:" + requesterId;
    String globalMinKey = "assistant:gemini:global-min";

    List<RateLimitRule> inMemoryRules =
        List.of(
            new RateLimitRule(
                userMinKey,
                limits.getFreeTextPerUserPerMinute(),
                ONE_MINUTE,
                "assistant_free_text_minute",
                false),
            new RateLimitRule(
                userDayKey,
                limits.getFreeTextPerUserPerDay(),
                ONE_DAY,
                "assistant_free_text_day",
                false),
            new RateLimitRule(
                globalMinKey,
                geminiGlobalPerMinuteBudget,
                ONE_MINUTE,
                "assistant_gemini_budget",
                true));

    GroupConsumeResult groupResult = rateLimiter.tryConsumeGroup(inMemoryRules);
    if (!groupResult.allowed()) {
      String scope = groupResult.rejectedScope();
      String message =
          switch (scope) {
            case "assistant_free_text_day" ->
                "Daily AI question limit reached for your account. Use the quick questions below or try again later.";
            case "assistant_gemini_budget" ->
                "Free-text AI routing is busy right now. Please wait "
                    + groupResult.retryAfterSeconds()
                    + " seconds or use the quick questions below.";
            default ->
                "Too many AI questions right now. Please wait "
                    + groupResult.retryAfterSeconds()
                    + " seconds or use the quick questions below.";
          };
      throw new RateLimitExceededException(groupResult.retryAfterSeconds(), scope, message);
    }

    LocalDate businessDate = BusinessDateUtils.today(clock);
    PersistentGeminiBudgetService.BudgetConsumeResult dailyResult =
        persistentGeminiBudgetService.tryConsumeDailyBudget(
            businessDate, geminiGlobalDailyBudget);
    if (!dailyResult.allowed()) {
      rateLimiter.releaseReserved(globalMinKey);
      rateLimiter.releaseReserved(userDayKey);
      rateLimiter.releaseReserved(userMinKey);
      throw new RateLimitExceededException(
          dailyResult.retryAfterSeconds(),
          "assistant_gemini_budget",
          "Daily AI routing capacity reached. Please use the quick questions below.");
    }
  }

  private AskResponse answerTodaySales(
      UUID scopedWorkspaceId, UUID requesterId, AssistantLanguage language) {
    WorkspaceOverviewResponse overview =
        overviewService.getWorkspaceOverview(scopedWorkspaceId, requesterId);
    TodaySalesData data =
        new TodaySalesData(
            overview.businessDate(),
            overview.salesTodayAmount(),
            overview.salesTodayCount(),
            overview.paymentsReceivedToday());

    boolean emptyResult =
        overview.salesTodayCount() == 0
            && overview.paymentsReceivedToday().compareTo(BigDecimal.ZERO) == 0;
    String dateText = formatDate(overview.businessDate());
    String salesText = formatInr(overview.salesTodayAmount());
    String paidText = formatInr(overview.paymentsReceivedToday());

    String headline;
    String explanation;
    if (language == AssistantLanguage.HINGLISH) {
      if (emptyResult) {
        headline = dateText + " (IST): Aaj abhi tak koi bikri ya payment record nahi hui hai.";
        explanation =
            "Aaj "
                + salesText
                + " ki bikri (0 receipts) aur "
                + paidText
                + " receive hue hain. Payments received today mein purani receipts par aaj mili vasooli bhi shamil hoti hai.";
      } else {
        headline =
            dateText
                + " (IST): Aaj "
                + salesText
                + " ki bikri ("
                + overview.salesTodayCount()
                + (overview.salesTodayCount() == 1 ? " receipt" : " receipts")
                + ") aur "
                + paidText
                + " mila.";
        explanation =
            "Payments received today mein aaj ki bikri ke saath purani receipts par aaj aaye payments bhi shamil hain.";
      }
    } else {
      if (emptyResult) {
        headline = "No sales or collections recorded yet on " + dateText + " (IST).";
        explanation =
            "Sales today total "
                + salesText
                + " (0 receipts) and payments received today total "
                + paidText
                + ". Payments received today include collections received today against earlier sales.";
      } else {
        headline =
            dateText
                + " (IST): "
                + salesText
                + " sold across "
                + overview.salesTodayCount()
                + (overview.salesTodayCount() == 1 ? " receipt" : " receipts")
                + ", with "
                + paidText
                + " received today.";
        explanation =
            "Payments received today include both money collected at sale and later payments received today against earlier sales.";
      }
    }

    return new AskResponse(
        "ANSWERED",
        AssistantOperation.TODAY_SALES_AND_COLLECTIONS,
        language,
        overview.businessDate(),
        headline,
        explanation,
        emptyResult,
        data,
        null,
        null,
        null,
        null,
        SUPPORTED_EXAMPLES);
  }

  private AskResponse answerReorderReview(UUID scopedWorkspaceId, AssistantLanguage language) {
    LocalDate endDate = BusinessDateUtils.today(clock);
    LocalDate startDate = endDate.minusDays(6);
    Instant windowStart = startDate.atStartOfDay(BusinessDateUtils.BUSINESS_ZONE).toInstant();
    Instant windowEnd =
        endDate.plusDays(1).atStartOfDay(BusinessDateUtils.BUSINESS_ZONE).toInstant();

    List<ProductEntity> allProducts =
        productRepository.findAllByWorkspaceIdOrderByNameAscCreatedAtAsc(scopedWorkspaceId);

    Map<UUID, Long> unitsSoldByProduct = new HashMap<>();
    long totalUnitsSold = 0L;
    for (ProductUnitsSoldAggregate row :
        saleLineRepository.sumUnitsSoldByProductInWindow(
            scopedWorkspaceId, windowStart, windowEnd)) {
      long sold = row.getUnitsSold();
      unitsSoldByProduct.put(row.getProductId(), sold);
      totalUnitsSold += sold;
    }
    boolean anySalesInPeriod = totalUnitsSold > 0;

    List<ReorderCandidate> candidates = new ArrayList<>();
    for (ProductEntity product : allProducts) {
      long soldLast7Days = unitsSoldByProduct.getOrDefault(product.getId(), 0L);
      ProductStatus status =
          InventoryService.computeStatus(
              product.getStockOnHand(), product.getLowStockThreshold());
      boolean belowOrAtThreshold = product.getStockOnHand() <= product.getLowStockThreshold();
      boolean highVelocity = soldLast7Days > 0 && product.getStockOnHand() <= soldLast7Days;
      if (belowOrAtThreshold || highVelocity) {
        candidates.add(new ReorderCandidate(product, status, soldLast7Days, belowOrAtThreshold));
      }
    }

    candidates.sort(
        Comparator.comparingInt((ReorderCandidate c) -> statusPriority(c.status()))
            .thenComparing(
                Comparator.comparingLong(ReorderCandidate::soldLast7Days).reversed())
            .thenComparingInt(c -> c.product().getStockOnHand())
            .thenComparing(c -> c.product().getName().toLowerCase(Locale.ROOT)));

    Map<UUID, String> supplierNamesById =
        supplierRepository.findAllByWorkspaceIdOrderByNameAscCreatedAtAsc(scopedWorkspaceId)
            .stream()
            .collect(Collectors.toMap(SupplierEntity::getId, SupplierEntity::getName));

    long totalFlagged = candidates.size();
    List<ReorderProductItem> items =
        candidates.stream()
            .limit(MAX_REORDER_ITEMS)
            .map(
                c ->
                    toReorderItem(
                        c,
                        anySalesInPeriod,
                        language,
                        c.product().getPreferredSupplierId() == null
                            ? null
                            : supplierNamesById.get(c.product().getPreferredSupplierId())))
            .toList();

    ReorderReviewData data =
        new ReorderReviewData(
            startDate,
            endDate,
            anySalesInPeriod,
            allProducts.size(),
            totalFlagged,
            items.size(),
            items);

    String rangeText = formatDate(startDate) + " – " + formatDate(endDate) + " (IST)";
    boolean emptyResult = items.isEmpty();

    String headline;
    String explanation;
    if (language == AssistantLanguage.HINGLISH) {
      if (allProducts.isEmpty()) {
        headline = "Abhi inventory mein koi product add nahi hai (" + rangeText + ").";
        explanation =
            "Reorder review ke liye pehle Inventory mein products aur unka low-stock threshold add karein. Is 7-din ke dauran koi sale record nahi hui.";
      } else if (emptyResult) {
        headline =
            "Sabhi "
                + allProducts.size()
                + " products abhi apne threshold se upar stock mein hain ("
                + rangeText
                + ").";
        explanation =
            anySalesInPeriod
                ? "Yeh sirf advisory jaankari hai; abhi kisi product par low-stock alert nahi hai."
                : "Is 7-din ki avadhi ("
                    + rangeText
                    + ") mein koi sale record nahi hui aur sabhi products threshold se upar hain.";
      } else {
        headline =
            totalFlagged
                + (totalFlagged == 1 ? " product" : " products")
                + " reorder review ke liye nazar aa rahe hain ("
                + rangeText
                + ").";
        explanation =
            (anySalesInPeriod
                    ? "Pichhle 7 business dinon ki bikri, current stock aur threshold ke aadhar par advisory review list. "
                    : "Is 7-din ki avadhi mein koi sale record nahi hui, lekin neeche diye products threshold par ya usse kam hain. ")
                + (totalFlagged > items.size()
                    ? items.size() + " mein se kul " + totalFlagged + " products dikhaye gaye hain."
                    : "Yeh sirf advisory sujhav hai — order dene se pehle shelf stock check karein.");
      }
    } else {
      if (allProducts.isEmpty()) {
        headline = "No products are in inventory yet (" + rangeText + ").";
        explanation =
            "Add products with opening stock and thresholds in Inventory first. No sales were recorded during this 7-day period.";
      } else if (emptyResult) {
        headline =
            "All "
                + allProducts.size()
                + " products are currently stocked above their thresholds ("
                + rangeText
                + ").";
        explanation =
            anySalesInPeriod
                ? "Advisory check complete: no products are at or below their low-stock thresholds."
                : "No sales were recorded during "
                    + rangeText
                    + ", and all products remain above their configured thresholds.";
      } else {
        headline =
            totalFlagged
                + (totalFlagged == 1 ? " product" : " products")
                + " flagged for advisory reorder review ("
                + rangeText
                + ").";
        explanation =
            (anySalesInPeriod
                    ? "Advisory summary using current stock, configured thresholds, and units sold across "
                        + rangeText
                        + ". "
                    : "No sales were recorded during "
                        + rangeText
                        + "; listed items are currently at or below their configured thresholds. ")
                + (totalFlagged > items.size()
                    ? "Showing " + items.size() + " of " + totalFlagged + " products."
                    : "Advisory only — verify shelf counts before placing supplier orders.");
      }
    }

    return new AskResponse(
        "ANSWERED",
        AssistantOperation.REORDER_STOCK_REVIEW,
        language,
        endDate,
        headline,
        explanation,
        emptyResult,
        null,
        data,
        null,
        null,
        null,
        SUPPORTED_EXAMPLES);
  }

  private AskResponse answerOverdueCustomers(UUID scopedWorkspaceId, AssistantLanguage language) {
    LocalDate businessDate = BusinessDateUtils.today(clock);
    BigDecimal zero = BigDecimal.ZERO.setScale(2, RoundingMode.UNNECESSARY);
    List<SaleEntity> openSales =
        saleRepository.findAllByWorkspaceIdAndBalanceDueGreaterThan(scopedWorkspaceId, zero);

    Map<UUID, List<SaleEntity>> overdueByCustomerId = new LinkedHashMap<>();
    BigDecimal totalOverdueAmount = zero;
    long totalOverdueReceipts = 0L;

    for (SaleEntity sale : openSales) {
      if (sale.getCustomerId() != null
          && BusinessDateUtils.isOverdue(sale.getBalanceDue(), sale.getDueDate(), businessDate)) {
        overdueByCustomerId
            .computeIfAbsent(sale.getCustomerId(), k -> new ArrayList<>())
            .add(sale);
        totalOverdueAmount = totalOverdueAmount.add(sale.getBalanceDue());
        totalOverdueReceipts++;
      }
    }

    if (overdueByCustomerId.isEmpty()) {
      OverdueCustomersData emptyData =
          new OverdueCustomersData(businessDate, zero, 0L, 0, 0L, 0, List.of());
      String dateText = formatDate(businessDate);
      String headline =
          language == AssistantLanguage.HINGLISH
              ? dateText + " (IST) tak kisi customer ka paisa overdue nahi hai."
              : "No customers have overdue balances as of " + dateText + " (IST).";
      String explanation =
          language == AssistantLanguage.HINGLISH
              ? "Sirf wahi credit receipts overdue maani jaati hain jinki due date beet chuki hai."
              : "Only unpaid receipts whose due date is before today's Asia/Kolkata business date count as overdue.";
      return new AskResponse(
          "ANSWERED",
          AssistantOperation.OVERDUE_CUSTOMERS,
          language,
          businessDate,
          headline,
          explanation,
          true,
          null,
          null,
          emptyData,
          null,
          null,
          SUPPORTED_EXAMPLES);
    }

    Map<UUID, CustomerEntity> customersById = new HashMap<>();
    for (CustomerEntity customer : customerRepository.findAllById(overdueByCustomerId.keySet())) {
      if (customer.getWorkspaceId().equals(scopedWorkspaceId)) {
        customersById.put(customer.getId(), customer);
      }
    }

    List<OverdueCustomerGroup> allGroups = new ArrayList<>();
    for (Map.Entry<UUID, List<SaleEntity>> entry : overdueByCustomerId.entrySet()) {
      UUID customerId = entry.getKey();
      CustomerEntity customer = customersById.get(customerId);
      List<SaleEntity> customerSales = entry.getValue();
      customerSales.sort(
          Comparator.comparing(SaleEntity::getDueDate).thenComparing(SaleEntity::getCreatedAt));

      BigDecimal customerTotal = zero;
      for (SaleEntity sale : customerSales) {
        customerTotal = customerTotal.add(sale.getBalanceDue());
      }

      List<OverdueCustomerReceipt> displayedReceipts =
          customerSales.stream()
              .limit(MAX_RECEIPTS_PER_CUSTOMER)
              .map(
                  s ->
                      new OverdueCustomerReceipt(
                          s.getId(), s.getSaleReference(), s.getBalanceDue(), s.getDueDate()))
              .toList();

      allGroups.add(
          new OverdueCustomerGroup(
              customerId,
              customer != null ? customer.getName() : "Customer",
              customer != null ? customer.getPhone() : null,
              customerTotal,
              customerSales.size(),
              displayedReceipts.size(),
              customerSales.getFirst().getDueDate(),
              displayedReceipts));
    }

    allGroups.sort(
        Comparator.comparing(OverdueCustomerGroup::oldestDueDate)
            .thenComparing(Comparator.comparing(OverdueCustomerGroup::overdueTotal).reversed())
            .thenComparing(g -> g.customerName().toLowerCase(Locale.ROOT)));

    List<OverdueCustomerGroup> displayedGroups =
        allGroups.stream().limit(MAX_OVERDUE_CUSTOMERS).toList();
    int displayedReceiptCount =
        displayedGroups.stream().mapToInt(OverdueCustomerGroup::displayedReceiptsForCustomer).sum();

    OverdueCustomersData data =
        new OverdueCustomersData(
            businessDate,
            totalOverdueAmount,
            allGroups.size(),
            displayedGroups.size(),
            totalOverdueReceipts,
            displayedReceiptCount,
            displayedGroups);

    String dateText = formatDate(businessDate);
    String totalText = formatInr(totalOverdueAmount);
    boolean limited =
        displayedGroups.size() < allGroups.size()
            || displayedReceiptCount < totalOverdueReceipts;

    String headline;
    String explanation;
    if (language == AssistantLanguage.HINGLISH) {
      headline =
          allGroups.size()
              + (allGroups.size() == 1 ? " customer par kul " : " customers par kul ")
              + totalText
              + " overdue hai ("
              + dateText
              + ").";
      explanation =
          limited
              ? allGroups.size()
                  + " mein se "
                  + displayedGroups.size()
                  + " customers aur "
                  + totalOverdueReceipts
                  + " mein se "
                  + displayedReceiptCount
                  + " overdue receipts dikhaye gaye hain."
              : "Har customer ka kul overdue balance alag dikhaya gaya hai, saath mein har individual receipt ka link hai.";
    } else {
      headline =
          totalText
              + " overdue across "
              + allGroups.size()
              + (allGroups.size() == 1 ? " customer" : " customers")
              + " ("
              + totalOverdueReceipts
              + (totalOverdueReceipts == 1 ? " receipt" : " receipts")
              + ") as of "
              + dateText
              + ".";
      explanation =
          limited
              ? "Showing "
                  + displayedGroups.size()
                  + " of "
                  + allGroups.size()
                  + " overdue customers ("
                  + displayedReceiptCount
                  + " of "
                  + totalOverdueReceipts
                  + " overdue receipts)."
              : "Customer overdue totals are shown separately from each individual receipt link.";
    }

    return new AskResponse(
        "ANSWERED",
        AssistantOperation.OVERDUE_CUSTOMERS,
        language,
        businessDate,
        headline,
        explanation,
        false,
        null,
        null,
        data,
        null,
        null,
        SUPPORTED_EXAMPLES);
  }

  private AskResponse answerOutstandingCustomers(
      UUID scopedWorkspaceId, AssistantLanguage language) {
    LocalDate businessDate = BusinessDateUtils.today(clock);
    BigDecimal zero = BigDecimal.ZERO.setScale(2, RoundingMode.UNNECESSARY);
    List<SaleEntity> openSales =
        saleRepository.findAllByWorkspaceIdAndBalanceDueGreaterThan(scopedWorkspaceId, zero);

    Map<UUID, List<SaleEntity>> openByCustomerId = new LinkedHashMap<>();
    BigDecimal totalOutstandingAmount = zero;
    BigDecimal totalOverdueAmount = zero;
    long totalOpenReceipts = 0L;

    for (SaleEntity sale : openSales) {
      totalOutstandingAmount = totalOutstandingAmount.add(sale.getBalanceDue());
      if (BusinessDateUtils.isOverdue(sale.getBalanceDue(), sale.getDueDate(), businessDate)) {
        totalOverdueAmount = totalOverdueAmount.add(sale.getBalanceDue());
      }
      if (sale.getCustomerId() != null) {
        openByCustomerId
            .computeIfAbsent(sale.getCustomerId(), k -> new ArrayList<>())
            .add(sale);
        totalOpenReceipts++;
      }
    }

    if (openByCustomerId.isEmpty()) {
      OutstandingCustomersData emptyData =
          new OutstandingCustomersData(businessDate, zero, zero, 0L, 0, 0L, 0, List.of());
      String dateText = formatDate(businessDate);
      String headline =
          language == AssistantLanguage.HINGLISH
              ? dateText + " (IST) tak kisi customer par koi paisa baaki nahi hai."
              : "No customers currently owe an unpaid balance as of " + dateText + " (IST).";
      String explanation =
          language == AssistantLanguage.HINGLISH
              ? "Sabhi credit receipts poori tarah paid hain."
              : "All customer credit receipts are settled.";
      return new AskResponse(
          "ANSWERED",
          AssistantOperation.OUTSTANDING_CUSTOMERS,
          language,
          businessDate,
          headline,
          explanation,
          true,
          null,
          null,
          null,
          emptyData,
          null,
          SUPPORTED_EXAMPLES);
    }

    Map<UUID, CustomerEntity> customersById = new HashMap<>();
    for (CustomerEntity customer : customerRepository.findAllById(openByCustomerId.keySet())) {
      if (customer.getWorkspaceId().equals(scopedWorkspaceId)) {
        customersById.put(customer.getId(), customer);
      }
    }

    List<OutstandingCustomerGroup> allGroups = new ArrayList<>();
    for (Map.Entry<UUID, List<SaleEntity>> entry : openByCustomerId.entrySet()) {
      UUID customerId = entry.getKey();
      CustomerEntity customer = customersById.get(customerId);
      List<SaleEntity> customerSales = entry.getValue();
      customerSales.sort(
          Comparator.comparing(
                  (SaleEntity s) ->
                      BusinessDateUtils.isOverdue(
                          s.getBalanceDue(), s.getDueDate(), businessDate))
              .reversed()
              .thenComparing(
                  SaleEntity::getDueDate, Comparator.nullsLast(Comparator.naturalOrder()))
              .thenComparing(SaleEntity::getCreatedAt));

      BigDecimal customerOutstanding = zero;
      BigDecimal customerOverdue = zero;
      LocalDate oldestDueDate = null;

      for (SaleEntity sale : customerSales) {
        customerOutstanding = customerOutstanding.add(sale.getBalanceDue());
        if (BusinessDateUtils.isOverdue(sale.getBalanceDue(), sale.getDueDate(), businessDate)) {
          customerOverdue = customerOverdue.add(sale.getBalanceDue());
        }
        if (sale.getDueDate() != null
            && (oldestDueDate == null || sale.getDueDate().isBefore(oldestDueDate))) {
          oldestDueDate = sale.getDueDate();
        }
      }

      List<OutstandingCustomerReceipt> displayedReceipts =
          customerSales.stream()
              .limit(MAX_RECEIPTS_PER_CUSTOMER)
              .map(
                  s ->
                      new OutstandingCustomerReceipt(
                          s.getId(),
                          s.getSaleReference(),
                          s.getBalanceDue(),
                          s.getDueDate(),
                          BusinessDateUtils.isOverdue(
                              s.getBalanceDue(), s.getDueDate(), businessDate),
                          s.getDueDate() != null && s.getDueDate().equals(businessDate)))
              .toList();

      allGroups.add(
          new OutstandingCustomerGroup(
              customerId,
              customer != null ? customer.getName() : "Customer",
              customer != null ? customer.getPhone() : null,
              customerOutstanding,
              customerOverdue,
              customerSales.size(),
              displayedReceipts.size(),
              oldestDueDate,
              displayedReceipts));
    }

    allGroups.sort(
        Comparator.comparing(
                (OutstandingCustomerGroup g) -> g.overdueAmount().compareTo(BigDecimal.ZERO) > 0)
            .reversed()
            .thenComparing(
                OutstandingCustomerGroup::oldestDueDate,
                Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(
                Comparator.comparing(OutstandingCustomerGroup::totalOutstanding).reversed())
            .thenComparing(g -> g.customerName().toLowerCase(Locale.ROOT)));

    List<OutstandingCustomerGroup> displayedGroups =
        allGroups.stream().limit(MAX_OVERDUE_CUSTOMERS).toList();
    int displayedReceiptCount =
        displayedGroups.stream()
            .mapToInt(OutstandingCustomerGroup::displayedReceiptsForCustomer)
            .sum();

    OutstandingCustomersData data =
        new OutstandingCustomersData(
            businessDate,
            totalOutstandingAmount,
            totalOverdueAmount,
            allGroups.size(),
            displayedGroups.size(),
            totalOpenReceipts,
            displayedReceiptCount,
            displayedGroups);

    String dateText = formatDate(businessDate);
    String outstandingText = formatInr(totalOutstandingAmount);
    String overdueText = formatInr(totalOverdueAmount);
    boolean limited =
        displayedGroups.size() < allGroups.size()
            || displayedReceiptCount < totalOpenReceipts;

    String headline;
    String explanation;
    if (language == AssistantLanguage.HINGLISH) {
      headline =
          allGroups.size()
              + (allGroups.size() == 1 ? " customer par kul " : " customers par kul ")
              + outstandingText
              + " baaki hai (jismein "
              + overdueText
              + " overdue hai, "
              + dateText
              + ").";
      explanation =
          limited
              ? allGroups.size()
                  + " mein se "
                  + displayedGroups.size()
                  + " customers dikhaye gaye hain. Upar diye totals poore workspace ke hain."
              : "Ismein overdue, due today, future-due aur bina due date wali sabhi unpaid receipts shamil hain.";
    } else {
      headline =
          outstandingText
              + " outstanding across "
              + allGroups.size()
              + (allGroups.size() == 1 ? " customer" : " customers")
              + " (including "
              + overdueText
              + " overdue) as of "
              + dateText
              + ".";
      explanation =
          limited
              ? "Showing "
                  + displayedGroups.size()
                  + " of "
                  + allGroups.size()
                  + " customers ("
                  + displayedReceiptCount
                  + " of "
                  + totalOpenReceipts
                  + " open receipts). Totals above cover the entire workspace."
              : "Includes all unpaid receipts (overdue, due today, upcoming, and undated) grouped by customer.";
    }

    return new AskResponse(
        "ANSWERED",
        AssistantOperation.OUTSTANDING_CUSTOMERS,
        language,
        businessDate,
        headline,
        explanation,
        false,
        null,
        null,
        null,
        data,
        null,
        SUPPORTED_EXAMPLES);
  }

  private AskResponse answerTopSellingProducts(
      UUID scopedWorkspaceId, AssistantLanguage language) {
    LocalDate endDate = BusinessDateUtils.today(clock);
    LocalDate startDate = endDate.minusDays(6);
    Instant windowStart = startDate.atStartOfDay(BusinessDateUtils.BUSINESS_ZONE).toInstant();
    Instant windowEnd =
        endDate.plusDays(1).atStartOfDay(BusinessDateUtils.BUSINESS_ZONE).toInstant();
    String rangeText = formatDate(startDate) + " – " + formatDate(endDate) + " (IST)";

    List<ProductSalesAggregate> aggregates =
        saleLineRepository.sumSalesByProductInWindow(scopedWorkspaceId, windowStart, windowEnd);

    if (aggregates.isEmpty()) {
      TopSellingProductsData emptyData =
          new TopSellingProductsData(startDate, endDate, 0L, 0, false, List.of());
      String headline =
          language == AssistantLanguage.HINGLISH
              ? "Pichhle 7 din (" + rangeText + ") mein koi bikri record nahi hui hai."
              : "No product sales were recorded in the last 7 days (" + rangeText + ").";
      String explanation =
          language == AssistantLanguage.HINGLISH
              ? "Sales mein koi bill confirm karne ke baad yahan top-selling products dikhai denge."
              : "Confirmed sales in Sales will appear here ranked by units sold across the 7-day window.";
      return new AskResponse(
          "ANSWERED",
          AssistantOperation.TOP_SELLING_PRODUCTS,
          language,
          endDate,
          headline,
          explanation,
          true,
          null,
          null,
          null,
          null,
          emptyData,
          SUPPORTED_EXAMPLES);
    }

    List<UUID> productIds = aggregates.stream().map(ProductSalesAggregate::getProductId).toList();
    Map<UUID, ProductEntity> productsById = new HashMap<>();
    for (ProductEntity p : productRepository.findAllById(productIds)) {
      if (p.getWorkspaceId().equals(scopedWorkspaceId)) {
        productsById.put(p.getId(), p);
      }
    }

    Map<Long, Integer> unitsFrequency = new HashMap<>();
    List<TopProductCandidate> candidates = new ArrayList<>();
    for (ProductSalesAggregate agg : aggregates) {
      long unitsSold = agg.getUnitsSold();
      BigDecimal salesValue =
          (agg.getSalesValue() == null ? BigDecimal.ZERO : agg.getSalesValue())
              .setScale(2, RoundingMode.HALF_UP);
      ProductEntity product = productsById.get(agg.getProductId());
      String name = product != null ? product.getName() : "Product";
      String sku = product != null ? product.getSku() : "";
      unitsFrequency.merge(unitsSold, 1, Integer::sum);
      candidates.add(new TopProductCandidate(agg.getProductId(), name, sku, unitsSold, salesValue));
    }

    candidates.sort(
        Comparator.comparingLong(TopProductCandidate::unitsSold)
            .reversed()
            .thenComparing(
                Comparator.comparing(TopProductCandidate::salesValue).reversed())
            .thenComparing(c -> c.name().toLowerCase(Locale.ROOT))
            .thenComparing(c -> c.sku().toLowerCase(Locale.ROOT))
            .thenComparing(TopProductCandidate::productId));

    List<TopSellingProductItem> rankedItems = new ArrayList<>();
    int limit = Math.min(MAX_REORDER_ITEMS, candidates.size());
    boolean anyTies = false;
    int currentRank = 0;
    long prevUnits = -1L;

    for (int i = 0; i < limit; i++) {
      TopProductCandidate c = candidates.get(i);
      if (c.unitsSold() != prevUnits) {
        currentRank = i + 1;
        prevUnits = c.unitsSold();
      }
      boolean tied = unitsFrequency.getOrDefault(c.unitsSold(), 0) > 1;
      if (tied) {
        anyTies = true;
      }
      rankedItems.add(
          new TopSellingProductItem(
              c.productId(),
              c.name(),
              c.sku(),
              c.unitsSold(),
              c.salesValue(),
              currentRank,
              tied));
    }

    TopSellingProductsData data =
        new TopSellingProductsData(
            startDate, endDate, candidates.size(), rankedItems.size(), anyTies, rankedItems);

    TopSellingProductItem leader = rankedItems.getFirst();
    String headline;
    String explanation;
    if (language == AssistantLanguage.HINGLISH) {
      headline =
          leader.tied()
              ? "Pichhle 7 din ("
                  + rangeText
                  + ") mein "
                  + leader.name()
                  + " aur anya product "
                  + leader.unitsSold()
                  + " units par tied hain."
              : "Pichhle 7 din ("
                  + rangeText
                  + ") mein "
                  + leader.name()
                  + " sabse zyada ("
                  + leader.unitsSold()
                  + (leader.unitsSold() == 1 ? " unit" : " units")
                  + ") bika.";
      explanation =
          (candidates.size() > rankedItems.size()
                  ? candidates.size()
                      + " mein se top "
                      + rankedItems.size()
                      + " products units sold ke hisaab se rank kiye gaye hain. "
                  : "Confirmed sale lines se units sold ke hisaab se ranking (last 7 days). ")
              + (anyTies
                  ? "Barabar units wale products ko tied dikhaya gaya hai (sales value se order)."
                  : "Sales value sale lines ke unit price se calculate ki gayi hai.");
    } else {
      headline =
          leader.tied()
              ? "Top sellers are tied at "
                  + leader.unitsSold()
                  + (leader.unitsSold() == 1 ? " unit" : " units")
                  + " over the last 7 days ("
                  + rangeText
                  + ")."
              : leader.name()
                  + " sold the most in the last 7 days ("
                  + rangeText
                  + ") with "
                  + leader.unitsSold()
                  + (leader.unitsSold() == 1 ? " unit" : " units")
                  + ".";
      explanation =
          (candidates.size() > rankedItems.size()
                  ? "Showing top "
                      + rankedItems.size()
                      + " of "
                      + candidates.size()
                      + " products sold by units across "
                      + rangeText
                      + ". "
                  : "Ranked by units sold from confirmed sale lines across " + rangeText + ". ")
              + (anyTies
                  ? "Products with equal quantities are marked as tied and ordered by sales value."
                  : "Sales value uses the historical prices stored on each sale line.");
    }

    return new AskResponse(
        "ANSWERED",
        AssistantOperation.TOP_SELLING_PRODUCTS,
        language,
        endDate,
        headline,
        explanation,
        false,
        null,
        null,
        null,
        null,
        data,
        SUPPORTED_EXAMPLES);
  }

  private AskResponse buildUnsupportedResponse(AssistantLanguage language) {
    LocalDate businessDate = BusinessDateUtils.today(clock);
    String headline =
        language == AssistantLanguage.HINGLISH
            ? "Yeh sawal abhi Ask BizPilot ke 5 supported reports mein nahi aata."
            : "This question is outside the five read-only reports Ask BizPilot supports right now.";
    String explanation =
        language == AssistantLanguage.HINGLISH
            ? "Aap aaj ki bikri aur vasooli, top-selling products, reorder stock review, baaki paisa (outstanding), ya overdue customers ke baare mein pooch sakte hain. Neeche diye example questions try karein."
            : "Ask BizPilot currently answers questions about today's sales and collections, top-selling products, products to review for reorder, customers who still owe money, and overdue customers. Try one of the supported examples below.";
    return new AskResponse(
        "UNSUPPORTED",
        AssistantOperation.UNSUPPORTED,
        language,
        businessDate,
        headline,
        explanation,
        false,
        null,
        null,
        null,
        null,
        null,
        SUPPORTED_EXAMPLES);
  }

  private static ReorderProductItem toReorderItem(
      ReorderCandidate candidate,
      boolean anySalesInPeriod,
      AssistantLanguage language,
      String preferredSupplierName) {
    ProductEntity p = candidate.product();
    String note;
    if (language == AssistantLanguage.HINGLISH) {
      if (candidate.status() == ProductStatus.OUT_OF_STOCK) {
        note =
            anySalesInPeriod
                ? "Advisory: stock 0 hai (threshold "
                    + p.getLowStockThreshold()
                    + "); restock review karein."
                : "Advisory: stock 0 hai aur pichhle 7 din mein koi sale nahi hui.";
      } else if (candidate.belowOrAtThreshold()) {
        note =
            "Advisory: current stock threshold ("
                + p.getLowStockThreshold()
                + ") par ya usse kam hai; reorder review karein.";
      } else {
        note =
            "Advisory: 7 din ki bikri ("
                + candidate.soldLast7Days()
                + ") current stock ("
                + p.getStockOnHand()
                + ") se match ya zyada hai.";
      }
    } else {
      if (candidate.status() == ProductStatus.OUT_OF_STOCK) {
        note =
            "Advisory: currently out of stock (threshold "
                + p.getLowStockThreshold()
                + "); review whether to reorder.";
      } else if (candidate.belowOrAtThreshold()) {
        note =
            "Advisory: stock is at or below threshold ("
                + p.getLowStockThreshold()
                + "); review before placing a reorder.";
      } else {
        note =
            "Advisory: 7-day sales ("
                + candidate.soldLast7Days()
                + ") equal or exceed current stock ("
                + p.getStockOnHand()
                + ").";
      }
    }
    return new ReorderProductItem(
        p.getId(),
        p.getName(),
        p.getSku(),
        p.getStockOnHand(),
        p.getLowStockThreshold(),
        candidate.status(),
        candidate.soldLast7Days(),
        p.getPreferredSupplierId(),
        preferredSupplierName,
        note);
  }

  private static int statusPriority(ProductStatus status) {
    return switch (status) {
      case OUT_OF_STOCK -> 0;
      case LOW_STOCK -> 1;
      case IN_STOCK -> 2;
    };
  }

  private static String formatDate(LocalDate date) {
    return date.format(DISPLAY_DATE_FMT);
  }

  private static String formatInr(BigDecimal amount) {
    BigDecimal normalized = amount.setScale(2, RoundingMode.HALF_UP);
    if (normalized.stripTrailingZeros().scale() <= 0) {
      return "₹" + normalized.toBigInteger().toString();
    }
    return "₹" + normalized.toPlainString();
  }

  private record ReorderCandidate(
      ProductEntity product,
      ProductStatus status,
      long soldLast7Days,
      boolean belowOrAtThreshold) {}

  private record TopProductCandidate(
      UUID productId, String name, String sku, long unitsSold, BigDecimal salesValue) {}
}
