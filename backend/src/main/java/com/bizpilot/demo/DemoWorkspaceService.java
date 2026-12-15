package com.bizpilot.demo;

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
import com.bizpilot.assistant.AssistantService;
import com.bizpilot.common.BusinessDateUtils;
import com.bizpilot.customers.CustomerDtos.CustomerDetailResponse;
import com.bizpilot.customers.CustomerDtos.CustomerReceiptSummary;
import com.bizpilot.customers.CustomerDtos.CustomerSummaryResponse;
import com.bizpilot.inventory.InventoryDtos.InventoryListResponse;
import com.bizpilot.inventory.InventoryDtos.ProductResponse;
import com.bizpilot.inventory.InventoryDtos.ProductStatus;
import com.bizpilot.inventory.InventoryDtos.StockMovementResponse;
import com.bizpilot.overview.OverviewDtos.ActivityEventType;
import com.bizpilot.overview.OverviewDtos.LowStockProductItem;
import com.bizpilot.overview.OverviewDtos.OverdueReceiptItem;
import com.bizpilot.overview.OverviewDtos.RecentActivityItem;
import com.bizpilot.overview.OverviewDtos.WorkspaceOverviewResponse;
import com.bizpilot.sales.SaleDtos.SaleLineResponse;
import com.bizpilot.sales.SaleDtos.SalePaymentResponse;
import com.bizpilot.sales.SaleDtos.SaleReceiptResponse;
import com.bizpilot.sales.SaleDtos.SaleSummaryResponse;
import com.bizpilot.suppliers.SupplierDtos.SupplierDetailResponse;
import com.bizpilot.suppliers.SupplierDtos.SupplierLinkedProductItem;
import com.bizpilot.suppliers.SupplierDtos.SupplierSummaryResponse;
import com.bizpilot.workspace.WorkspaceDtos.WorkspaceDetailResponse;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Stateless, read-only demo workspace service for Patel Stores.
 *
 * <p>Computes all inventory, sales, payment, customer, supplier, overview, and assistant figures
 * deterministically from synthetic event records relative to the injected {@link Clock} without
 * touching PostgreSQL, HTTP sessions, or the Gemini API.
 */
@Service
public class DemoWorkspaceService {

  public static final UUID DEMO_WORKSPACE_ID =
      UUID.fromString("00000000-0000-0000-0000-00000000de10");
  public static final String DEMO_BUSINESS_NAME = "Patel Stores";
  public static final String DEMO_OWNER_NAME = "Rajesh Patel (Demo)";
  public static final String DEMO_OWNER_EMAIL = "demo@patelstores.example";

  private static final DateTimeFormatter DISPLAY_DATE_FMT =
      DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

  private final Clock clock;
  private final AtomicReference<DemoSnapshot> cachedSnapshot = new AtomicReference<>();

  public DemoWorkspaceService(Clock clock) {
    this.clock = clock;
  }

  private DemoSnapshot getSnapshot() {
    LocalDate today = BusinessDateUtils.today(clock);
    DemoSnapshot existing = cachedSnapshot.get();
    if (existing != null && existing.businessDate().equals(today)) {
      return existing;
    }
    DemoSnapshot fresh = buildSnapshot(today);
    cachedSnapshot.compareAndSet(existing, fresh);
    DemoSnapshot latest = cachedSnapshot.get();
    return (latest != null && latest.businessDate().equals(today)) ? latest : fresh;
  }

  private record SupplierSeed(
      UUID id,
      String name,
      String contactPerson,
      String phone,
      String notes,
      int createdDaysAgo) {}

  private record ProductSeed(
      UUID id,
      String name,
      String sku,
      BigDecimal sellingPrice,
      int openingStock,
      int lowStockThreshold,
      UUID preferredSupplierId) {}

  private record AdjustmentSeed(
      UUID id, UUID productId, int delta, String reason, int daysAgo, int hourIst, int minIst) {}

  private record CustomerSeed(UUID id, String name, String phone, int createdDaysAgo) {}

  private record SaleLineSeed(UUID productId, int quantity) {}

  private record SaleSeed(
      UUID id,
      String reference,
      UUID customerId,
      int daysAgo,
      int hourIst,
      int minIst,
      BigDecimal amountReceivedAtSale,
      Integer dueDateOffsetDays,
      List<SaleLineSeed> items) {}

  private record LaterPaymentSeed(
      UUID id, UUID saleId, BigDecimal amount, int daysAgo, int hourIst, int minIst) {}

  private record DemoSnapshot(
      LocalDate businessDate,
      WorkspaceDetailResponse workspace,
      List<SupplierSummaryResponse> suppliers,
      Map<UUID, SupplierDetailResponse> supplierDetails,
      List<ProductResponse> products,
      Map<UUID, ProductResponse> productMap,
      Map<UUID, List<StockMovementResponse>> movementsByProduct,
      List<SaleSummaryResponse> sales,
      Map<UUID, SaleReceiptResponse> receiptsById,
      List<CustomerSummaryResponse> customers,
      Map<UUID, CustomerDetailResponse> customerDetails,
      WorkspaceOverviewResponse overview,
      Map<UUID, Long> unitsSoldLast7Days) {}

  private static final List<SupplierSeed> SUPPLIER_SEEDS =
      List.of(
          new SupplierSeed(
              UUID.fromString("10000000-0000-0000-0000-000000000101"),
              "Shree Stationery Distributors",
              "Harish Mehta",
              "+91 98200 11201",
              "Notebooks, pens, markers",
              20),
          new SupplierSeed(
              UUID.fromString("10000000-0000-0000-0000-000000000102"),
              "Narmada Paper Mart",
              "Deepa Joshi",
              "+91 98200 11202",
              "A4 reams, registers, bill books",
              19),
          new SupplierSeed(
              UUID.fromString("10000000-0000-0000-0000-000000000103"),
              "Navneet Office Supplies",
              "Kunal Shah",
              "+91 98200 11203",
              "Staplers, adhesives, calculators",
              18));

  private static final List<ProductSeed> PRODUCT_SEEDS =
      List.of(
          new ProductSeed(
              UUID.fromString("30000000-0000-0000-0000-000000000301"),
              "Classmate A5 Spiral Notebook",
              "NB-A5",
              new BigDecimal("200.00"),
              24,
              10,
              SUPPLIER_SEEDS.get(0).id()),
          new ProductSeed(
              UUID.fromString("30000000-0000-0000-0000-000000000302"),
              "Reynolds Trimax Blue Gel Pen",
              "PEN-TRI",
              new BigDecimal("50.00"),
              30,
              10,
              SUPPLIER_SEEDS.get(0).id()),
          new ProductSeed(
              UUID.fromString("30000000-0000-0000-0000-000000000303"),
              "Kangaro Stapler No. 10",
              "STP-K10",
              new BigDecimal("160.00"),
              10,
              6,
              SUPPLIER_SEEDS.get(2).id()),
          new ProductSeed(
              UUID.fromString("30000000-0000-0000-0000-000000000304"),
              "Fevicol MR 100ml Bottle",
              "ADH-FEV",
              new BigDecimal("45.00"),
              20,
              8,
              SUPPLIER_SEEDS.get(2).id()),
          new ProductSeed(
              UUID.fromString("30000000-0000-0000-0000-000000000305"),
              "JK Copier A4 Paper (500 Sheets)",
              "PAP-A4",
              new BigDecimal("320.00"),
              35,
              10,
              SUPPLIER_SEEDS.get(1).id()),
          new ProductSeed(
              UUID.fromString("30000000-0000-0000-0000-000000000306"),
              "Camlin Whiteboard Marker Set (4)",
              "MRK-WB4",
              new BigDecimal("140.00"),
              30,
              8,
              SUPPLIER_SEEDS.get(0).id()),
          new ProductSeed(
              UUID.fromString("30000000-0000-0000-0000-000000000307"),
              "Cello Butterflow Ball Pen (10s)",
              "PEN-CBF10",
              new BigDecimal("110.00"),
              50,
              12,
              SUPPLIER_SEEDS.get(0).id()),
          new ProductSeed(
              UUID.fromString("30000000-0000-0000-0000-000000000308"),
              "Long Account Ledger Register 300p",
              "REG-300",
              new BigDecimal("260.00"),
              25,
              6,
              SUPPLIER_SEEDS.get(1).id()),
          new ProductSeed(
              UUID.fromString("30000000-0000-0000-0000-000000000309"),
              "Stick-On Sticky Notes 3x3 Pack",
              "STK-3X3",
              new BigDecimal("65.00"),
              40,
              10,
              SUPPLIER_SEEDS.get(2).id()),
          new ProductSeed(
              UUID.fromString("30000000-0000-0000-0000-000000000310"),
              "Nataraj HB Pencil Box (10s)",
              "PCL-NAT10",
              new BigDecimal("60.00"),
              45,
              10,
              SUPPLIER_SEEDS.get(0).id()),
          new ProductSeed(
              UUID.fromString("30000000-0000-0000-0000-000000000311"),
              "Spring Cobra File Folder (Pack 5)",
              "FIL-COB5",
              new BigDecimal("175.00"),
              28,
              8,
              SUPPLIER_SEEDS.get(1).id()),
          new ProductSeed(
              UUID.fromString("30000000-0000-0000-0000-000000000312"),
              "Casio Desktop Calculator 12-Digit",
              "CAL-12D",
              new BigDecimal("650.00"),
              12,
              3,
              SUPPLIER_SEEDS.get(2).id()),
          new ProductSeed(
              UUID.fromString("30000000-0000-0000-0000-000000000313"),
              "Oddy Carbonless Bill Book 3-Copy",
              "BIL-3CP",
              new BigDecimal("180.00"),
              30,
              8,
              SUPPLIER_SEEDS.get(1).id()));

  private static final List<AdjustmentSeed> ADJUSTMENT_SEEDS =
      List.of(
          new AdjustmentSeed(
              UUID.fromString("40000000-0000-0000-0000-000000000401"),
              PRODUCT_SEEDS.get(4).id(),
              10,
              "Carton unpack verification",
              10,
              11,
              0),
          new AdjustmentSeed(
              UUID.fromString("40000000-0000-0000-0000-000000000402"),
              PRODUCT_SEEDS.get(9).id(),
              -3,
              "Opened display pack",
              8,
              16,
              30),
          new AdjustmentSeed(
              UUID.fromString("40000000-0000-0000-0000-000000000403"),
              PRODUCT_SEEDS.get(2).id(),
              2,
              "Shelf recount",
              7,
              12,
              15),
          new AdjustmentSeed(
              UUID.fromString("40000000-0000-0000-0000-000000000404"),
              PRODUCT_SEEDS.get(0).id(),
              -2,
              "Damaged covers",
              1,
              18,
              45));

  private static final List<CustomerSeed> CUSTOMER_SEEDS =
      List.of(
          new CustomerSeed(
              UUID.fromString("20000000-0000-0000-0000-000000000201"),
              "Meera Traders",
              "+91 98111 00001",
              15),
          new CustomerSeed(
              UUID.fromString("20000000-0000-0000-0000-000000000202"),
              "Kiran Coaching Centre",
              "+91 98111 00002",
              14),
          new CustomerSeed(
              UUID.fromString("20000000-0000-0000-0000-000000000203"),
              "Aarav Enterprises",
              "+91 98111 00003",
              13),
          new CustomerSeed(
              UUID.fromString("20000000-0000-0000-0000-000000000204"),
              "Suman Book Depot",
              "+91 98111 00004",
              12),
          new CustomerSeed(
              UUID.fromString("20000000-0000-0000-0000-000000000205"),
              "Deccan Design Studio",
              "+91 98111 00005",
              11));

  private static final List<SaleSeed> SALE_SEEDS =
      List.of(
          // day-8: Paid sale from Deccan Design Studio
          new SaleSeed(
              UUID.fromString("50000000-0000-0000-0000-000000000501"),
              "SALE-1041",
              CUSTOMER_SEEDS.get(4).id(),
              8,
              15,
              10,
              new BigDecimal("1000.00"),
              null,
              List.of(
                  new SaleLineSeed(PRODUCT_SEEDS.get(11).id(), 1),
                  new SaleLineSeed(PRODUCT_SEEDS.get(10).id(), 2))),
          // day-6: Walk-in paid sale
          new SaleSeed(
              UUID.fromString("50000000-0000-0000-0000-000000000502"),
              "SALE-1042",
              null,
              6,
              11,
              20,
              new BigDecimal("2120.00"),
              null,
              List.of(
                  new SaleLineSeed(PRODUCT_SEEDS.get(4).id(), 5),
                  new SaleLineSeed(PRODUCT_SEEDS.get(7).id(), 2))),
          // day-5: Overdue credit sale for Kiran Coaching Centre (due day-2, Rs 1200 overdue)
          new SaleSeed(
              UUID.fromString("50000000-0000-0000-0000-000000000503"),
              "SALE-1043",
              CUSTOMER_SEEDS.get(1).id(),
              5,
              13,
              40,
              new BigDecimal("500.00"),
              -2,
              List.of(
                  new SaleLineSeed(PRODUCT_SEEDS.get(0).id(), 6),
                  new SaleLineSeed(PRODUCT_SEEDS.get(1).id(), 10))),
          // day-4: Paid sale from Deccan Design Studio
          new SaleSeed(
              UUID.fromString("50000000-0000-0000-0000-000000000504"),
              "SALE-1044",
              CUSTOMER_SEEDS.get(4).id(),
              4,
              17,
              5,
              new BigDecimal("1165.00"),
              null,
              List.of(
                  new SaleLineSeed(PRODUCT_SEEDS.get(5).id(), 6),
                  new SaleLineSeed(PRODUCT_SEEDS.get(8).id(), 5))),
          // day-3: Credit sale for Meera Traders (due day-1) + later payment today -> Rs 500 overdue
          new SaleSeed(
              UUID.fromString("50000000-0000-0000-0000-000000000505"),
              "SALE-1045",
              CUSTOMER_SEEDS.get(0).id(),
              3,
              14,
              25,
              new BigDecimal("640.00"),
              -1,
              List.of(
                  new SaleLineSeed(PRODUCT_SEEDS.get(0).id(), 4),
                  new SaleLineSeed(PRODUCT_SEEDS.get(2).id(), 4))),
          // day-2: Undated credit sale for Aarav Enterprises (No due date -> Rs 2000 outstanding)
          new SaleSeed(
              UUID.fromString("50000000-0000-0000-0000-000000000506"),
              "SALE-1046",
              CUSTOMER_SEEDS.get(2).id(),
              2,
              16,
              15,
              new BigDecimal("1280.00"),
              null,
              List.of(
                  new SaleLineSeed(PRODUCT_SEEDS.get(4).id(), 8),
                  new SaleLineSeed(PRODUCT_SEEDS.get(12).id(), 4))),
          // day-1: Credit sale due today for Suman Book Depot (dueToday = true -> Rs 800 outstanding, 0 overdue)
          new SaleSeed(
              UUID.fromString("50000000-0000-0000-0000-000000000507"),
              "SALE-1047",
              CUSTOMER_SEEDS.get(3).id(),
              1,
              12,
              50,
              new BigDecimal("860.00"),
              0,
              List.of(
                  new SaleLineSeed(PRODUCT_SEEDS.get(1).id(), 14),
                  new SaleLineSeed(PRODUCT_SEEDS.get(9).id(), 10),
                  new SaleLineSeed(PRODUCT_SEEDS.get(3).id(), 8))),
          // today: Walk-in fully paid counter sale
          new SaleSeed(
              UUID.fromString("50000000-0000-0000-0000-000000000508"),
              "SALE-1048",
              null,
              0,
              9,
              30,
              new BigDecimal("3160.00"),
              null,
              List.of(
                  new SaleLineSeed(PRODUCT_SEEDS.get(6).id(), 12),
                  new SaleLineSeed(PRODUCT_SEEDS.get(4).id(), 4),
                  new SaleLineSeed(PRODUCT_SEEDS.get(5).id(), 4))),
          // today: Credit sale due today+5 for Kiran Coaching Centre (future-due -> Rs 1000 outstanding, 0 overdue)
          new SaleSeed(
              UUID.fromString("50000000-0000-0000-0000-000000000509"),
              "SALE-1049",
              CUSTOMER_SEEDS.get(1).id(),
              0,
              11,
              15,
              new BigDecimal("710.00"),
              5,
              List.of(
                  new SaleLineSeed(PRODUCT_SEEDS.get(0).id(), 4),
                  new SaleLineSeed(PRODUCT_SEEDS.get(3).id(), 6),
                  new SaleLineSeed(PRODUCT_SEEDS.get(2).id(), 4))));

  private static final List<LaterPaymentSeed> LATER_PAYMENT_SEEDS =
      List.of(
          new LaterPaymentSeed(
              UUID.fromString("60000000-0000-0000-0000-000000000601"),
              SALE_SEEDS.get(4).id(),
              new BigDecimal("300.00"),
              0,
              10,
              20));

  public WorkspaceDetailResponse getWorkspaceDetail() {
    return getSnapshot().workspace();
  }

  public InventoryListResponse listProducts(String q, boolean needsAttention, String supplierFilter) {
    DemoSnapshot snap = getSnapshot();
    String needle = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
    String filterVal = supplierFilter == null ? "" : supplierFilter.trim();

    List<ProductResponse> filtered =
        snap.products().stream()
            .filter(
                p ->
                    needle.isEmpty()
                        || p.name().toLowerCase(Locale.ROOT).contains(needle)
                        || p.sku().toLowerCase(Locale.ROOT).contains(needle))
            .filter(
                p ->
                    !needsAttention
                        || p.status() == ProductStatus.LOW_STOCK
                        || p.status() == ProductStatus.OUT_OF_STOCK)
            .filter(
                p -> {
                  if (filterVal.isEmpty()) {
                    return true;
                  }
                  if ("NONE".equalsIgnoreCase(filterVal) || "UNASSIGNED".equalsIgnoreCase(filterVal)) {
                    return p.preferredSupplierId() == null;
                  }
                  return p.preferredSupplierId() != null
                      && p.preferredSupplierId().toString().equalsIgnoreCase(filterVal);
                })
            .toList();

    long needsAttentionTotal =
        snap.products().stream()
            .filter(
                p ->
                    p.status() == ProductStatus.LOW_STOCK
                        || p.status() == ProductStatus.OUT_OF_STOCK)
            .count();

    return new InventoryListResponse(snap.products().size(), needsAttentionTotal, filtered);
  }

  public List<StockMovementResponse> listMovements(UUID productId) {
    DemoSnapshot snap = getSnapshot();
    List<StockMovementResponse> list = snap.movementsByProduct().get(productId);
    if (list == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Demo product not found.");
    }
    return list;
  }

  public List<SaleSummaryResponse> listRecentSales() {
    return getSnapshot().sales();
  }

  public SaleReceiptResponse getSaleReceipt(UUID saleId) {
    SaleReceiptResponse receipt = getSnapshot().receiptsById().get(saleId);
    if (receipt == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Demo receipt not found.");
    }
    return receipt;
  }

  public List<CustomerSummaryResponse> listCustomers(String q) {
    DemoSnapshot snap = getSnapshot();
    String needle = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
    if (needle.isEmpty()) {
      return snap.customers();
    }
    return snap.customers().stream()
        .filter(
            c ->
                c.name().toLowerCase(Locale.ROOT).contains(needle)
                    || (c.phone() != null && c.phone().toLowerCase(Locale.ROOT).contains(needle)))
        .toList();
  }

  public CustomerDetailResponse getCustomerDetail(UUID customerId) {
    CustomerDetailResponse detail = getSnapshot().customerDetails().get(customerId);
    if (detail == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Demo customer not found.");
    }
    return detail;
  }

  public List<SupplierSummaryResponse> listSuppliers(String q) {
    DemoSnapshot snap = getSnapshot();
    String needle = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
    if (needle.isEmpty()) {
      return snap.suppliers();
    }
    return snap.suppliers().stream()
        .filter(
            s ->
                s.name().toLowerCase(Locale.ROOT).contains(needle)
                    || (s.contactPerson() != null
                        && s.contactPerson().toLowerCase(Locale.ROOT).contains(needle))
                    || (s.phone() != null && s.phone().toLowerCase(Locale.ROOT).contains(needle)))
        .toList();
  }

  public SupplierDetailResponse getSupplierDetail(UUID supplierId) {
    SupplierDetailResponse detail = getSnapshot().supplierDetails().get(supplierId);
    if (detail == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Demo supplier not found.");
    }
    return detail;
  }

  public WorkspaceOverviewResponse getOverview() {
    return getSnapshot().overview();
  }

  public AskResponse askAssistant(
      AssistantOperation requestedOperation, AssistantLanguage requestedLanguage) {
    DemoSnapshot snap = getSnapshot();
    AssistantOperation op =
        requestedOperation != null ? requestedOperation : AssistantOperation.TODAY_SALES_AND_COLLECTIONS;
    AssistantLanguage lang =
        requestedLanguage != null ? requestedLanguage : AssistantLanguage.HINGLISH;

    return switch (op) {
      case TODAY_SALES_AND_COLLECTIONS -> answerTodaySales(snap, lang);
      case REORDER_STOCK_REVIEW -> answerReorderReview(snap, lang);
      case OVERDUE_CUSTOMERS -> answerOverdueCustomers(snap, lang);
      case OUTSTANDING_CUSTOMERS -> answerOutstandingCustomers(snap, lang);
      case TOP_SELLING_PRODUCTS -> answerTopSellingProducts(snap, lang);
      case UNSUPPORTED ->
          new AskResponse(
              "UNSUPPORTED",
              AssistantOperation.UNSUPPORTED,
              lang,
              snap.businessDate(),
              lang == AssistantLanguage.HINGLISH
                  ? "Yeh sawal Ask BizPilot ke 5 demo reports se bahar hai."
                  : "This question is outside the five read-only reports Ask BizPilot supports.",
              lang == AssistantLanguage.HINGLISH
                  ? "Demo mode mein niche diye 5 quick questions try karein. Live Gemini free-text AI ke liye apna workspace banayein."
                  : "Try one of the 5 quick questions below in Demo mode, or create your own workspace for live Gemini AI.",
              false,
              null,
              null,
              null,
              null,
              null,
              AssistantService.SUPPORTED_EXAMPLES);
    };
  }

  private AskResponse answerTodaySales(DemoSnapshot snap, AssistantLanguage language) {
    WorkspaceOverviewResponse ov = snap.overview();
    TodaySalesData data =
        new TodaySalesData(
            ov.businessDate(),
            ov.salesTodayAmount(),
            ov.salesTodayCount(),
            ov.paymentsReceivedToday());

    String dateText = formatDate(ov.businessDate());
    String salesText = formatInr(ov.salesTodayAmount());
    String paidText = formatInr(ov.paymentsReceivedToday());

    String headline =
        language == AssistantLanguage.HINGLISH
            ? dateText
                + " (IST): Aaj "
                + salesText
                + " ki bikri ("
                + ov.salesTodayCount()
                + " receipts) aur "
                + paidText
                + " mila."
            : "Today ("
                + dateText
                + " IST): "
                + salesText
                + " in sales across "
                + ov.salesTodayCount()
                + " receipts, with "
                + paidText
                + " collected.";

    String explanation =
        language == AssistantLanguage.HINGLISH
            ? "Payments received today mein aaj ki bikri ke saath purani receipts par aaj aaye payments (jaise SALE-1045 par ₹300) bhi shamil hain."
            : "Payments received today includes collections received at sale plus ₹300 collected today against earlier receipt SALE-1045.";

    return new AskResponse(
        "ANSWERED",
        AssistantOperation.TODAY_SALES_AND_COLLECTIONS,
        language,
        ov.businessDate(),
        headline,
        explanation,
        false,
        data,
        null,
        null,
        null,
        null,
        List.of());
  }

  private AskResponse answerReorderReview(DemoSnapshot snap, AssistantLanguage language) {
    LocalDate endDate = snap.businessDate();
    LocalDate startDate = endDate.minusDays(6);

    List<ReorderProductItem> items =
        snap.products().stream()
            .filter(
                p ->
                    p.status() == ProductStatus.OUT_OF_STOCK
                        || p.status() == ProductStatus.LOW_STOCK)
            .map(
                p -> {
                  long sold7d = snap.unitsSoldLast7Days().getOrDefault(p.id(), 0L);
                  String note =
                      p.status() == ProductStatus.LOW_STOCK && sold7d > 0
                          ? "Low stock (" + p.stockOnHand() + " left) with " + sold7d + " sold in last 7 days."
                          : "At or below threshold (" + p.lowStockThreshold() + ").";
                  return new ReorderProductItem(
                      p.id(),
                      p.name(),
                      p.sku(),
                      p.stockOnHand(),
                      p.lowStockThreshold(),
                      p.status(),
                      sold7d,
                      p.preferredSupplierId(),
                      p.preferredSupplierName(),
                      note);
                })
            .toList();

    ReorderReviewData data =
        new ReorderReviewData(
            startDate,
            endDate,
            true,
            snap.products().size(),
            items.size(),
            items.size(),
            items);

    String headline =
        language == AssistantLanguage.HINGLISH
            ? items.size() + " low-stock products ko reorder ke liye review karna chahiye."
            : items.size() + " low-stock products need reorder review right now.";
    String explanation =
        language == AssistantLanguage.HINGLISH
            ? "Stock thresholds aur "
                + formatDate(startDate)
                + " se "
                + formatDate(endDate)
                + " (IST) ki 7-day sales ke hisaab se advisory list."
            : "Advisory review based on configured low-stock thresholds and 7-day sales ("
                + formatDate(startDate)
                + " – "
                + formatDate(endDate)
                + " IST).";

    return new AskResponse(
        "ANSWERED",
        AssistantOperation.REORDER_STOCK_REVIEW,
        language,
        snap.businessDate(),
        headline,
        explanation,
        false,
        null,
        data,
        null,
        null,
        null,
        List.of());
  }

  private AskResponse answerOverdueCustomers(DemoSnapshot snap, AssistantLanguage language) {
    List<OverdueCustomerGroup> groups = new ArrayList<>();
    BigDecimal totalOverdue = BigDecimal.ZERO;
    long totalOverdueReceipts = 0;

    for (CustomerSeed c : CUSTOMER_SEEDS) {
      CustomerDetailResponse detail = snap.customerDetails().get(c.id());
      List<OverdueCustomerReceipt> overdueReceipts =
          detail.openReceipts().stream()
              .filter(CustomerReceiptSummary::overdue)
              .sorted(Comparator.comparing(CustomerReceiptSummary::dueDate))
              .map(
                  r ->
                      new OverdueCustomerReceipt(
                          r.saleId(), r.saleReference(), r.balanceDue(), r.dueDate()))
              .toList();
      if (!overdueReceipts.isEmpty()) {
        BigDecimal custOverdue =
            overdueReceipts.stream()
                .map(OverdueCustomerReceipt::balanceDue)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        totalOverdue = totalOverdue.add(custOverdue);
        totalOverdueReceipts += overdueReceipts.size();
        groups.add(
            new OverdueCustomerGroup(
                c.id(),
                c.name(),
                c.phone(),
                custOverdue,
                overdueReceipts.size(),
                overdueReceipts.size(),
                overdueReceipts.getFirst().dueDate(),
                overdueReceipts));
      }
    }
    groups.sort(Comparator.comparing(OverdueCustomerGroup::overdueTotal).reversed());

    OverdueCustomersData data =
        new OverdueCustomersData(
            snap.businessDate(),
            totalOverdue,
            groups.size(),
            groups.size(),
            totalOverdueReceipts,
            (int) totalOverdueReceipts,
            groups);

    String headline =
        language == AssistantLanguage.HINGLISH
            ? groups.size()
                + " customers par kul "
                + formatInr(totalOverdue)
                + " overdue hai ("
                + formatDate(snap.businessDate())
                + ")."
            : groups.size()
                + " customers have "
                + formatInr(totalOverdue)
                + " overdue as of "
                + formatDate(snap.businessDate())
                + ".";
    String explanation =
        language == AssistantLanguage.HINGLISH
            ? "Sirf wahi receipts shamil hain jinki due date aaj ("
                + formatDate(snap.businessDate())
                + " IST) se pehle thi."
            : "Includes only unpaid balances whose due date fell strictly before "
                + formatDate(snap.businessDate())
                + " (IST).";

    return new AskResponse(
        "ANSWERED",
        AssistantOperation.OVERDUE_CUSTOMERS,
        language,
        snap.businessDate(),
        headline,
        explanation,
        false,
        null,
        null,
        data,
        null,
        null,
        List.of());
  }

  private AskResponse answerOutstandingCustomers(DemoSnapshot snap, AssistantLanguage language) {
    List<OutstandingCustomerGroup> groups = new ArrayList<>();
    BigDecimal totalOutstanding = BigDecimal.ZERO;
    BigDecimal totalOverdue = BigDecimal.ZERO;
    long totalReceipts = 0;

    for (CustomerSeed c : CUSTOMER_SEEDS) {
      CustomerDetailResponse detail = snap.customerDetails().get(c.id());
      if (detail.totalOutstanding().compareTo(BigDecimal.ZERO) > 0) {
        List<OutstandingCustomerReceipt> receipts =
            detail.openReceipts().stream()
                .map(
                    r ->
                        new OutstandingCustomerReceipt(
                            r.saleId(),
                            r.saleReference(),
                            r.balanceDue(),
                            r.dueDate(),
                            r.overdue(),
                            r.dueDate() != null && r.dueDate().equals(snap.businessDate())))
                .toList();
        totalOutstanding = totalOutstanding.add(detail.totalOutstanding());
        totalOverdue = totalOverdue.add(detail.overdueAmount());
        totalReceipts += receipts.size();
        groups.add(
            new OutstandingCustomerGroup(
                c.id(),
                c.name(),
                c.phone(),
                detail.totalOutstanding(),
                detail.overdueAmount(),
                receipts.size(),
                receipts.size(),
                detail.openReceipts().stream()
                    .map(CustomerReceiptSummary::dueDate)
                    .filter(d -> d != null)
                    .min(LocalDate::compareTo)
                    .orElse(null),
                receipts));
      }
    }
    groups.sort(Comparator.comparing(OutstandingCustomerGroup::totalOutstanding).reversed());

    OutstandingCustomersData data =
        new OutstandingCustomersData(
            snap.businessDate(),
            totalOutstanding,
            totalOverdue,
            groups.size(),
            groups.size(),
            totalReceipts,
            (int) totalReceipts,
            groups);

    String headline =
        language == AssistantLanguage.HINGLISH
            ? groups.size()
                + " customers par kul "
                + formatInr(totalOutstanding)
                + " baaki hai (jismein se "
                + formatInr(totalOverdue)
                + " overdue hai)."
            : groups.size()
                + " customers owe "
                + formatInr(totalOutstanding)
                + " in total, including "
                + formatInr(totalOverdue)
                + " overdue.";
    String explanation =
        language == AssistantLanguage.HINGLISH
            ? "Ismein overdue, aaj due, future due aur bina due date wale sabhi unpaid balances shamil hain."
            : "Includes overdue, due-today, future-due, and undated unpaid receipts as of "
                + formatDate(snap.businessDate())
                + " (IST).";

    return new AskResponse(
        "ANSWERED",
        AssistantOperation.OUTSTANDING_CUSTOMERS,
        language,
        snap.businessDate(),
        headline,
        explanation,
        false,
        null,
        null,
        null,
        data,
        null,
        List.of());
  }

  private AskResponse answerTopSellingProducts(DemoSnapshot snap, AssistantLanguage language) {
    LocalDate endDate = snap.businessDate();
    LocalDate startDate = endDate.minusDays(6);

    record SoldAgg(ProductResponse product, long units, BigDecimal value) {}
    List<SoldAgg> ranked = new ArrayList<>();

    for (ProductResponse p : snap.products()) {
      long units = snap.unitsSoldLast7Days().getOrDefault(p.id(), 0L);
      if (units > 0) {
        BigDecimal value = p.sellingPrice().multiply(BigDecimal.valueOf(units));
        ranked.add(new SoldAgg(p, units, value));
      }
    }
    ranked.sort(
        Comparator.comparingLong(SoldAgg::units)
            .reversed()
            .thenComparing(a -> a.product().name()));

    List<SoldAgg> top5 = ranked.stream().limit(5).toList();
    List<TopSellingProductItem> items = new ArrayList<>();
    Map<Long, Long> unitCounts = new HashMap<>();
    for (SoldAgg agg : top5) {
      unitCounts.merge(agg.units(), 1L, Long::sum);
    }
    int currentRank = 0;
    long prevUnits = -1;
    boolean anyTies = false;
    for (int i = 0; i < top5.size(); i++) {
      SoldAgg agg = top5.get(i);
      if (agg.units() != prevUnits) {
        currentRank = i + 1;
        prevUnits = agg.units();
      }
      boolean tied = unitCounts.getOrDefault(agg.units(), 0L) > 1L;
      if (tied) {
        anyTies = true;
      }
      items.add(
          new TopSellingProductItem(
              agg.product().id(),
              agg.product().name(),
              agg.product().sku(),
              agg.units(),
              agg.value(),
              currentRank,
              tied));
    }

    TopSellingProductsData data =
        new TopSellingProductsData(startDate, endDate, ranked.size(), items.size(), anyTies, items);

    TopSellingProductItem leader = items.getFirst();
    String headline =
        language == AssistantLanguage.HINGLISH
            ? formatDate(startDate)
                + " se "
                + formatDate(endDate)
                + ": "
                + leader.name()
                + " ("
                + leader.sku()
                + ") sabse zyada "
                + leader.unitsSold()
                + " units bika."
            : "Top seller ("
                + formatDate(startDate)
                + " – "
                + formatDate(endDate)
                + " IST): "
                + leader.name()
                + " ("
                + leader.sku()
                + ") with "
                + leader.unitsSold()
                + " units sold.";
    String explanation =
        language == AssistantLanguage.HINGLISH
            ? "Pichhle 7 IST calendar dates mein confirm hui sales lines par aadharit ranking (well-stocked items sahit)."
            : "Ranked by confirmed units sold across the last 7 Asia/Kolkata calendar dates, including well-stocked products.";

    return new AskResponse(
        "ANSWERED",
        AssistantOperation.TOP_SELLING_PRODUCTS,
        language,
        snap.businessDate(),
        headline,
        explanation,
        false,
        null,
        null,
        null,
        null,
        data,
        List.of());
  }

  private DemoSnapshot buildSnapshot(LocalDate today) {
    LocalDate sevenDayStart = today.minusDays(6);

    Map<UUID, SupplierSeed> supplierMap = new HashMap<>();
    for (SupplierSeed s : SUPPLIER_SEEDS) {
      supplierMap.put(s.id(), s);
    }

    Map<UUID, CustomerSeed> customerMap = new HashMap<>();
    for (CustomerSeed c : CUSTOMER_SEEDS) {
      customerMap.put(c.id(), c);
    }

    Map<UUID, ProductSeed> seedById = new HashMap<>();
    for (ProductSeed p : PRODUCT_SEEDS) {
      seedById.put(p.id(), p);
    }

    // Build chronological events per product to guarantee exact running balance & stockOnHand.
    record StockEvent(
        UUID id,
        UUID productId,
        String movementType,
        UUID saleId,
        int delta,
        String reason,
        Instant at) {}

    List<StockEvent> allStockEvents = new ArrayList<>();
    Instant workspaceCreatedAt = istInstant(today, 21, 9, 0);
    for (int i = 0; i < PRODUCT_SEEDS.size(); i++) {
      ProductSeed p = PRODUCT_SEEDS.get(i);
      allStockEvents.add(
          new StockEvent(
              UUID.nameUUIDFromBytes(("open-" + p.sku()).getBytes()),
              p.id(),
              "OPENING_STOCK",
              null,
              p.openingStock(),
              "Opening stock",
              istInstant(today, 14, 9, 10 + i)));
    }
    for (AdjustmentSeed adj : ADJUSTMENT_SEEDS) {
      allStockEvents.add(
          new StockEvent(
              adj.id(),
              adj.productId(),
              "ADJUSTMENT",
              null,
              adj.delta(),
              adj.reason(),
              istInstant(today, adj.daysAgo(), adj.hourIst(), adj.minIst())));
    }
    for (SaleSeed sale : SALE_SEEDS) {
      Instant saleAt = istInstant(today, sale.daysAgo(), sale.hourIst(), sale.minIst());
      for (int li = 0; li < sale.items().size(); li++) {
        SaleLineSeed line = sale.items().get(li);
        allStockEvents.add(
            new StockEvent(
                UUID.nameUUIDFromBytes((sale.reference() + "-" + li).getBytes()),
                line.productId(),
                "SALE",
                sale.id(),
                -line.quantity(),
                "Sale " + sale.reference(),
                saleAt));
      }
    }
    allStockEvents.sort(Comparator.comparing(StockEvent::at).thenComparing(StockEvent::id));

    Map<UUID, Integer> stockByProduct = new HashMap<>();
    Map<UUID, Instant> updatedByProduct = new HashMap<>();
    Map<UUID, List<StockMovementResponse>> movementsByProduct = new HashMap<>();
    for (ProductSeed p : PRODUCT_SEEDS) {
      stockByProduct.put(p.id(), 0);
      movementsByProduct.put(p.id(), new ArrayList<>());
    }
    for (StockEvent ev : allStockEvents) {
      int before = stockByProduct.get(ev.productId());
      int after = before + ev.delta();
      stockByProduct.put(ev.productId(), after);
      updatedByProduct.put(ev.productId(), ev.at());
      movementsByProduct
          .get(ev.productId())
          .add(
              new StockMovementResponse(
                  ev.id(),
                  ev.movementType(),
                  ev.saleId(),
                  ev.delta(),
                  before,
                  after,
                  ev.reason(),
                  ev.at()));
    }
    // UI expects newest movements first; freeze lists for lock-free shared snapshot safety
    Map<UUID, List<StockMovementResponse>> frozenMovements = new HashMap<>();
    for (Map.Entry<UUID, List<StockMovementResponse>> entry : movementsByProduct.entrySet()) {
      entry.getValue().sort(Comparator.comparing(StockMovementResponse::createdAt).reversed());
      frozenMovements.put(entry.getKey(), List.copyOf(entry.getValue()));
    }

    List<ProductResponse> products = new ArrayList<>();
    Map<UUID, ProductResponse> productMap = new HashMap<>();
    for (int i = 0; i < PRODUCT_SEEDS.size(); i++) {
      ProductSeed p = PRODUCT_SEEDS.get(i);
      int stock = stockByProduct.get(p.id());
      ProductStatus status =
          stock == 0
              ? ProductStatus.OUT_OF_STOCK
              : stock <= p.lowStockThreshold() ? ProductStatus.LOW_STOCK : ProductStatus.IN_STOCK;
      SupplierSeed sup = p.preferredSupplierId() != null ? supplierMap.get(p.preferredSupplierId()) : null;
      ProductResponse resp =
          new ProductResponse(
              p.id(),
              p.name(),
              p.sku(),
              p.sellingPrice(),
              stock,
              p.lowStockThreshold(),
              status,
              sup != null ? sup.id() : null,
              sup != null ? sup.name() : null,
              istInstant(today, 14, 9, 10 + i),
              updatedByProduct.get(p.id()));
      products.add(resp);
      productMap.put(p.id(), resp);
    }

    // Build suppliers + linked products
    List<SupplierSummaryResponse> suppliers = new ArrayList<>();
    Map<UUID, SupplierDetailResponse> supplierDetails = new HashMap<>();
    for (SupplierSeed s : SUPPLIER_SEEDS) {
      List<SupplierLinkedProductItem> linked =
          products.stream()
              .filter(p -> s.id().equals(p.preferredSupplierId()))
              .map(
                  p ->
                      new SupplierLinkedProductItem(
                          p.id(),
                          p.name(),
                          p.sku(),
                          p.sellingPrice(),
                          p.stockOnHand(),
                          p.lowStockThreshold(),
                          p.status()))
              .toList();
      Instant supAt = istInstant(today, s.createdDaysAgo(), 10, 0);
      suppliers.add(
          new SupplierSummaryResponse(
              s.id(), s.name(), s.contactPerson(), s.phone(), s.notes(), linked.size(), supAt, supAt));
      supplierDetails.put(
          s.id(),
          new SupplierDetailResponse(
              s.id(), s.name(), s.contactPerson(), s.phone(), s.notes(), linked, supAt, supAt));
    }

    // Build sales, later payments, units sold in last 7 IST days, and recent activity
    Map<UUID, List<LaterPaymentSeed>> laterBySale = new HashMap<>();
    for (LaterPaymentSeed lp : LATER_PAYMENT_SEEDS) {
      laterBySale.computeIfAbsent(lp.saleId(), k -> new ArrayList<>()).add(lp);
    }

    Map<UUID, Long> unitsSoldLast7Days = new HashMap<>();
    List<SaleSummaryResponse> sales = new ArrayList<>();
    Map<UUID, SaleReceiptResponse> receiptsById = new HashMap<>();
    List<RecentActivityItem> activityItems = new ArrayList<>();

    BigDecimal salesTodayAmount = BigDecimal.ZERO;
    long salesTodayCount = 0;
    BigDecimal paymentsReceivedToday = BigDecimal.ZERO;

    for (SaleSeed s : SALE_SEEDS) {
      Instant saleAt = istInstant(today, s.daysAgo(), s.hourIst(), s.minIst());
      LocalDate saleDateIst = saleAt.atZone(BusinessDateUtils.BUSINESS_ZONE).toLocalDate();
      boolean inLast7Days = !saleDateIst.isBefore(sevenDayStart) && !saleDateIst.isAfter(today);

      List<SaleLineResponse> lines = new ArrayList<>();
      BigDecimal totalAmount = BigDecimal.ZERO;
      int totalUnits = 0;
      for (int li = 0; li < s.items().size(); li++) {
        SaleLineSeed line = s.items().get(li);
        ProductResponse prod = productMap.get(line.productId());
        BigDecimal lineTotal = prod.sellingPrice().multiply(BigDecimal.valueOf(line.quantity()));
        totalAmount = totalAmount.add(lineTotal);
        totalUnits += line.quantity();
        if (inLast7Days) {
          unitsSoldLast7Days.merge(prod.id(), (long) line.quantity(), Long::sum);
        }
        lines.add(
            new SaleLineResponse(
                UUID.nameUUIDFromBytes((s.reference() + "-line-" + li).getBytes()),
                prod.id(),
                prod.name(),
                prod.sku(),
                prod.sellingPrice(),
                line.quantity(),
                lineTotal));
      }

      List<LaterPaymentSeed> laterSeeds = laterBySale.getOrDefault(s.id(), List.of());
      List<SalePaymentResponse> laterResponses = new ArrayList<>();
      BigDecimal laterTotal = BigDecimal.ZERO;
      for (LaterPaymentSeed lp : laterSeeds) {
        Instant lpAt = istInstant(today, lp.daysAgo(), lp.hourIst(), lp.minIst());
        laterTotal = laterTotal.add(lp.amount());
        laterResponses.add(
            new SalePaymentResponse(
                lp.id(), "demo-pay-" + lp.id(), "LATER_PAYMENT", lp.amount(), lpAt));
        if (lpAt.atZone(BusinessDateUtils.BUSINESS_ZONE).toLocalDate().equals(today)) {
          paymentsReceivedToday = paymentsReceivedToday.add(lp.amount());
        }
        CustomerSeed lpCust = customerMap.get(s.customerId());
        activityItems.add(
            new RecentActivityItem(
                ActivityEventType.LATER_PAYMENT,
                lp.id(),
                lpAt,
                s.id(),
                s.reference(),
                null,
                null,
                lp.id(),
                lp.amount(),
                lpCust != null ? lpCust.id() : null,
                lpCust != null ? lpCust.name() : null,
                null,
                null,
                null,
                null,
                null,
                null,
                null));
      }

      BigDecimal amountPaid = s.amountReceivedAtSale().add(laterTotal);
      BigDecimal balanceDue = totalAmount.subtract(amountPaid).max(BigDecimal.ZERO);
      LocalDate dueDate = s.dueDateOffsetDays() != null ? today.plusDays(s.dueDateOffsetDays()) : null;
      boolean overdue =
          balanceDue.compareTo(BigDecimal.ZERO) > 0 && dueDate != null && dueDate.isBefore(today);
      CustomerSeed cust = s.customerId() != null ? customerMap.get(s.customerId()) : null;

      if (saleDateIst.equals(today)) {
        salesTodayAmount = salesTodayAmount.add(totalAmount);
        salesTodayCount++;
        paymentsReceivedToday = paymentsReceivedToday.add(s.amountReceivedAtSale());
      }

      activityItems.add(
          new RecentActivityItem(
              ActivityEventType.SALE_RECORDED,
              s.id(),
              saleAt,
              s.id(),
              s.reference(),
              totalAmount,
              s.amountReceivedAtSale(),
              null,
              null,
              cust != null ? cust.id() : null,
              cust != null ? cust.name() : null,
              null,
              null,
              null,
              null,
              null,
              null,
              null));

      SaleSummaryResponse summary =
          new SaleSummaryResponse(
              s.id(),
              s.reference(),
              cust != null ? cust.id() : null,
              cust != null ? cust.name() : null,
              totalAmount,
              s.amountReceivedAtSale(),
              amountPaid,
              balanceDue,
              dueDate,
              overdue,
              lines.size(),
              totalUnits,
              saleAt);
      sales.add(summary);

      receiptsById.put(
          s.id(),
          new SaleReceiptResponse(
              s.id(),
              s.reference(),
              "demo-sale-" + s.reference(),
              cust != null ? cust.id() : null,
              cust != null ? cust.name() : null,
              cust != null ? cust.phone() : null,
              totalAmount,
              s.amountReceivedAtSale(),
              amountPaid,
              balanceDue,
              dueDate,
              overdue,
              today,
              saleAt,
              List.copyOf(lines),
              List.copyOf(laterResponses)));
    }

    // Add manual adjustment events into Recent Activity
    for (AdjustmentSeed adj : ADJUSTMENT_SEEDS) {
      ProductResponse prod = productMap.get(adj.productId());
      StockMovementResponse matchingMovement =
          movementsByProduct.get(adj.productId()).stream()
              .filter(m -> m.id().equals(adj.id()))
              .findFirst()
              .orElseThrow();
      activityItems.add(
          new RecentActivityItem(
              ActivityEventType.STOCK_ADJUSTMENT,
              adj.id(),
              matchingMovement.createdAt(),
              null,
              null,
              null,
              null,
              null,
              null,
              null,
              null,
              prod.id(),
              prod.name(),
              prod.sku(),
              matchingMovement.quantityDelta(),
              matchingMovement.balanceBefore(),
              matchingMovement.balanceAfter(),
              adj.reason()));
    }

    sales.sort(Comparator.comparing(SaleSummaryResponse::createdAt).reversed());
    activityItems.sort(
        Comparator.comparing(RecentActivityItem::occurredAt)
            .reversed()
            .thenComparing(RecentActivityItem::eventId));
    List<RecentActivityItem> recent10 = activityItems.stream().limit(10).toList();

    // Build customer summaries and detail receipts
    List<CustomerSummaryResponse> customers = new ArrayList<>();
    Map<UUID, CustomerDetailResponse> customerDetails = new HashMap<>();
    BigDecimal outstandingNow = BigDecimal.ZERO;
    BigDecimal overdueNow = BigDecimal.ZERO;
    List<OverdueReceiptItem> overdueReceiptItems = new ArrayList<>();

    for (CustomerSeed c : CUSTOMER_SEEDS) {
      List<SaleReceiptResponse> custReceipts =
          receiptsById.values().stream()
              .filter(r -> c.id().equals(r.customerId()))
              .sorted(Comparator.comparing(SaleReceiptResponse::createdAt).reversed())
              .toList();

      List<CustomerReceiptSummary> openReceipts = new ArrayList<>();
      List<CustomerReceiptSummary> paidReceipts = new ArrayList<>();
      BigDecimal custOutstanding = BigDecimal.ZERO;
      BigDecimal custOverdue = BigDecimal.ZERO;
      int overdueCount = 0;

      for (SaleReceiptResponse r : custReceipts) {
        CustomerReceiptSummary rs =
            new CustomerReceiptSummary(
                r.id(),
                r.saleReference(),
                r.totalAmount(),
                r.initialPaidAmount(),
                r.amountPaid(),
                r.balanceDue(),
                r.dueDate(),
                r.overdue(),
                r.createdAt());
        if (r.balanceDue().compareTo(BigDecimal.ZERO) > 0) {
          openReceipts.add(rs);
          custOutstanding = custOutstanding.add(r.balanceDue());
          outstandingNow = outstandingNow.add(r.balanceDue());
          if (r.overdue()) {
            custOverdue = custOverdue.add(r.balanceDue());
            overdueNow = overdueNow.add(r.balanceDue());
            overdueCount++;
            overdueReceiptItems.add(
                new OverdueReceiptItem(
                    r.id(), r.saleReference(), c.id(), c.name(), r.balanceDue(), r.dueDate()));
          }
        } else {
          paidReceipts.add(rs);
        }
      }

      Instant custAt = istInstant(today, c.createdDaysAgo(), 10, 0);
      customers.add(
          new CustomerSummaryResponse(
              c.id(),
              c.name(),
              c.phone(),
              custOutstanding,
              custOverdue,
              openReceipts.size(),
              overdueCount,
              today,
              custAt,
              custAt));
      customerDetails.put(
          c.id(),
          new CustomerDetailResponse(
              c.id(),
              c.name(),
              c.phone(),
              today,
              custOutstanding,
              custOverdue,
              List.copyOf(openReceipts),
              List.copyOf(paidReceipts)));
    }

    overdueReceiptItems.sort(Comparator.comparing(OverdueReceiptItem::dueDate));

    List<LowStockProductItem> attentionProducts =
        products.stream()
            .filter(
                p ->
                    p.status() == ProductStatus.OUT_OF_STOCK
                        || p.status() == ProductStatus.LOW_STOCK)
            .sorted(
                Comparator.comparingInt(
                        (ProductResponse p) -> p.status() == ProductStatus.OUT_OF_STOCK ? 0 : 1)
                    .thenComparingInt(ProductResponse::stockOnHand))
            .toList()
            .stream()
            .map(
                p ->
                    new LowStockProductItem(
                        p.id(),
                        p.name(),
                        p.sku(),
                        p.stockOnHand(),
                        p.lowStockThreshold(),
                        p.status()))
            .toList();

    overdueReceiptItems.sort(
        Comparator.comparing(OverdueReceiptItem::dueDate)
            .thenComparing(OverdueReceiptItem::saleReference));

    WorkspaceOverviewResponse overview =
        new WorkspaceOverviewResponse(
            today,
            salesTodayAmount,
            salesTodayCount,
            paymentsReceivedToday,
            outstandingNow,
            overdueNow,
            products.size(),
            attentionProducts.size(),
            attentionProducts.stream().limit(5).toList(),
            overdueReceiptItems.size(),
            overdueReceiptItems.stream().limit(5).toList(),
            recent10);

    WorkspaceDetailResponse workspace =
        new WorkspaceDetailResponse(
            DEMO_WORKSPACE_ID,
            DEMO_BUSINESS_NAME,
            DEMO_OWNER_NAME,
            DEMO_OWNER_EMAIL,
            products.size(),
            workspaceCreatedAt);

    return new DemoSnapshot(
        today,
        workspace,
        List.copyOf(suppliers),
        Map.copyOf(supplierDetails),
        List.copyOf(products),
        Map.copyOf(productMap),
        Map.copyOf(frozenMovements),
        List.copyOf(sales),
        Map.copyOf(receiptsById),
        List.copyOf(customers),
        Map.copyOf(customerDetails),
        overview,
        Map.copyOf(unitsSoldLast7Days));
  }

  private static Instant istInstant(LocalDate today, int daysAgo, int hour, int minute) {
    return today
        .minusDays(daysAgo)
        .atTime(hour, minute)
        .atZone(BusinessDateUtils.BUSINESS_ZONE)
        .toInstant();
  }

  private static String formatDate(LocalDate date) {
    return date.format(DISPLAY_DATE_FMT);
  }

  private static String formatInr(BigDecimal amount) {
    NumberFormat nf = NumberFormat.getNumberInstance(Locale.forLanguageTag("en-IN"));
    nf.setMinimumFractionDigits(amount.stripTrailingZeros().scale() > 0 ? 2 : 0);
    nf.setMaximumFractionDigits(2);
    return "₹" + nf.format(amount);
  }
}
