package com.bizpilot.sales;

import com.bizpilot.common.BusinessDateUtils;
import com.bizpilot.customers.CustomerEntity;
import com.bizpilot.customers.CustomerNotFoundException;
import com.bizpilot.customers.CustomerRepository;
import com.bizpilot.inventory.ProductEntity;
import com.bizpilot.inventory.ProductNotFoundException;
import com.bizpilot.inventory.ProductRepository;
import com.bizpilot.inventory.StockMovementEntity;
import com.bizpilot.inventory.StockMovementRepository;
import com.bizpilot.sales.SaleDtos.ConfirmSaleLineRequest;
import com.bizpilot.sales.SaleDtos.ConfirmSaleRequest;
import com.bizpilot.sales.SaleDtos.InsufficientStockDetails;
import com.bizpilot.sales.SaleDtos.InsufficientStockItem;
import com.bizpilot.sales.SaleDtos.PriceChangedDetails;
import com.bizpilot.sales.SaleDtos.RecordPaymentRequest;
import com.bizpilot.sales.SaleDtos.RevisedLineInfo;
import com.bizpilot.sales.SaleDtos.SaleLineResponse;
import com.bizpilot.sales.SaleDtos.SalePaymentResponse;
import com.bizpilot.sales.SaleDtos.SaleReceiptResponse;
import com.bizpilot.sales.SaleDtos.SaleSummaryResponse;
import com.bizpilot.workspace.WorkspaceEntity;
import com.bizpilot.workspace.WorkspaceService;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class SaleService {

  private final WorkspaceService workspaceService;
  private final ProductRepository productRepository;
  private final StockMovementRepository stockMovementRepository;
  private final SaleRepository saleRepository;
  private final SaleLineRepository saleLineRepository;
  private final SalePaymentRepository salePaymentRepository;
  private final CustomerRepository customerRepository;
  private final TransactionTemplate transactionTemplate;
  private final EntityManager entityManager;
  private final Clock clock;

  public SaleService(
      WorkspaceService workspaceService,
      ProductRepository productRepository,
      StockMovementRepository stockMovementRepository,
      SaleRepository saleRepository,
      SaleLineRepository saleLineRepository,
      SalePaymentRepository salePaymentRepository,
      CustomerRepository customerRepository,
      TransactionTemplate transactionTemplate,
      EntityManager entityManager,
      Clock clock) {
    this.workspaceService = workspaceService;
    this.productRepository = productRepository;
    this.stockMovementRepository = stockMovementRepository;
    this.saleRepository = saleRepository;
    this.saleLineRepository = saleLineRepository;
    this.salePaymentRepository = salePaymentRepository;
    this.customerRepository = customerRepository;
    this.transactionTemplate = transactionTemplate;
    this.entityManager = entityManager;
    this.clock = clock;
  }

  public SaleReceiptResponse confirmPaidSale(
      UUID workspaceId, UUID requesterId, ConfirmSaleRequest request) {
    WorkspaceEntity workspace = workspaceService.requireOwnedWorkspace(workspaceId, requesterId);
    UUID scopedWorkspaceId = workspace.getId();
    String normalizedRequestId = request.requestId().trim();
    LocalDate businessDate = BusinessDateUtils.today(clock);

    try {
      return transactionTemplate.execute(
          status ->
              executeConfirmInTransaction(
                  scopedWorkspaceId, normalizedRequestId, request, businessDate));
    } catch (DataIntegrityViolationException ex) {
      return transactionTemplate.execute(
          status -> {
            Optional<SaleEntity> existing =
                saleRepository.findByWorkspaceIdAndRequestId(
                    scopedWorkspaceId, normalizedRequestId);
            if (existing.isPresent()) {
              verifyExistingSaleMatchesRequest(scopedWorkspaceId, existing.get(), request);
              return toReceipt(scopedWorkspaceId, existing.get(), businessDate);
            }
            throw ex;
          });
    }
  }

  public SaleReceiptResponse recordReceiptPayment(
      UUID workspaceId, UUID saleId, UUID requesterId, RecordPaymentRequest request) {
    WorkspaceEntity workspace = workspaceService.requireOwnedWorkspace(workspaceId, requesterId);
    UUID scopedWorkspaceId = workspace.getId();
    String normalizedRequestId = request.requestId().trim();
    BigDecimal paymentAmount = normalizeMoney(request.amount(), "Payment amount");
    if (paymentAmount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new InvalidSalePaymentException("Payment amount must be greater than zero.");
    }
    LocalDate businessDate = BusinessDateUtils.today(clock);

    try {
      return transactionTemplate.execute(
          status ->
              executePaymentInTransaction(
                  scopedWorkspaceId, saleId, normalizedRequestId, paymentAmount, businessDate));
    } catch (DataIntegrityViolationException ex) {
      return transactionTemplate.execute(
          status -> {
            Optional<SalePaymentEntity> existingPayment =
                salePaymentRepository.findByWorkspaceIdAndRequestId(
                    scopedWorkspaceId, normalizedRequestId);
            if (existingPayment.isPresent()) {
              verifyRetryMatchesPayment(existingPayment.get(), saleId, paymentAmount);
              SaleEntity sale =
                  saleRepository
                      .findByIdAndWorkspaceId(saleId, scopedWorkspaceId)
                      .orElseThrow(() -> new SaleNotFoundException("Sale receipt not found."));
              return toReceipt(scopedWorkspaceId, sale, businessDate);
            }
            throw ex;
          });
    }
  }

  private SaleReceiptResponse executeConfirmInTransaction(
      UUID scopedWorkspaceId,
      String normalizedRequestId,
      ConfirmSaleRequest request,
      LocalDate businessDate) {
    Optional<SaleEntity> existing =
        saleRepository.findByWorkspaceIdAndRequestId(scopedWorkspaceId, normalizedRequestId);
    if (existing.isPresent()) {
      verifyExistingSaleMatchesRequest(scopedWorkspaceId, existing.get(), request);
      return toReceipt(scopedWorkspaceId, existing.get(), businessDate);
    }

    CustomerEntity customer = null;
    if (request.customerId() != null) {
      customer =
          customerRepository
              .findByIdAndWorkspaceId(request.customerId(), scopedWorkspaceId)
              .orElseThrow(
                  () -> new CustomerNotFoundException("Customer not found in this workspace."));
    }

    // Merge duplicate product lines while preserving display order
    Map<UUID, MergedCartLine> mergedLines = new LinkedHashMap<>();
    for (ConfirmSaleLineRequest line : request.items()) {
      mergedLines.merge(
          line.productId(),
          new MergedCartLine(line.productId(), line.quantity(), line.expectedUnitPrice()),
          (a, b) -> {
            int sumQty;
            try {
              sumQty = Math.addExact(a.quantity(), b.quantity());
            } catch (ArithmeticException ex) {
              throw new InvalidSalePaymentException("Quantity exceeds supported limit.");
            }
            if (sumQty > 1_000_000) {
              throw new InvalidSalePaymentException("Quantity must be at most 1,000,000.");
            }
            return new MergedCartLine(
                a.productId(),
                sumQty,
                b.expectedUnitPrice() != null ? b.expectedUnitPrice() : a.expectedUnitPrice());
          });
    }

    // Lock products in consistent UUID order to prevent deadlocks across concurrent buyers.
    List<UUID> sortedIds =
        mergedLines.keySet().stream().sorted(Comparator.comparing(UUID::toString)).toList();

    Map<UUID, ProductEntity> lockedProducts = new HashMap<>();
    for (UUID productId : sortedIds) {
      ProductEntity locked =
          productRepository
              .findByIdAndWorkspaceIdForUpdate(productId, scopedWorkspaceId)
              .orElseThrow(
                  () -> new ProductNotFoundException("Product not found in this workspace."));
      lockedProducts.put(productId, locked);
    }

    boolean anyPriceChanged = false;
    List<RevisedLineInfo> revisedInfos = new ArrayList<>();
    BigDecimal grandTotal = BigDecimal.ZERO.setScale(2, RoundingMode.UNNECESSARY);
    List<InsufficientStockItem> insufficientItems = new ArrayList<>();

    for (MergedCartLine line : mergedLines.values()) {
      ProductEntity product = lockedProducts.get(line.productId());
      BigDecimal currentPrice = product.getSellingPrice().setScale(2, RoundingMode.HALF_UP);
      BigDecimal lineTotal =
          currentPrice
              .multiply(BigDecimal.valueOf(line.quantity()))
              .setScale(2, RoundingMode.UNNECESSARY);
      grandTotal = grandTotal.add(lineTotal);

      if (line.expectedUnitPrice() != null) {
        BigDecimal expected = normalizeMoney(line.expectedUnitPrice(), "Expected unit price");
        if (currentPrice.compareTo(expected) != 0) {
          anyPriceChanged = true;
        }
      }

      revisedInfos.add(
          new RevisedLineInfo(
              product.getId(),
              product.getName(),
              product.getSku(),
              currentPrice,
              line.quantity(),
              lineTotal));

      if (product.getStockOnHand() < line.quantity()) {
        insufficientItems.add(
            new InsufficientStockItem(
                product.getId(),
                product.getName(),
                product.getSku(),
                line.quantity(),
                product.getStockOnHand()));
      }
    }

    if (anyPriceChanged) {
      throw new SalePriceChangedException(
          "One or more product prices changed since review. Please review the revised total and confirm again.",
          new PriceChangedDetails(revisedInfos, grandTotal));
    }

    if (!insufficientItems.isEmpty()) {
      InsufficientStockItem first = insufficientItems.getFirst();
      String message =
          "Insufficient stock for "
              + first.productName()
              + " ("
              + first.sku()
              + "): requested "
              + first.requestedQuantity()
              + ", only "
              + first.availableStock()
              + " on hand.";
      throw new SaleInsufficientStockException(
          message, new InsufficientStockDetails(insufficientItems));
    }

    BigDecimal initialPaid =
        request.amountReceived() == null
            ? grandTotal
            : normalizeMoney(request.amountReceived(), "Amount received");

    if (initialPaid.compareTo(BigDecimal.ZERO) < 0) {
      throw new InvalidSalePaymentException("Amount received cannot be negative.");
    }
    if (initialPaid.compareTo(grandTotal) > 0) {
      throw new InvalidSalePaymentException(
          "Amount received cannot exceed the sale total of ₹" + grandTotal.toPlainString() + ".");
    }

    BigDecimal balanceDue = grandTotal.subtract(initialPaid).setScale(2, RoundingMode.UNNECESSARY);
    if (balanceDue.compareTo(BigDecimal.ZERO) > 0 && customer == null) {
      throw new CustomerRequiredForCreditException(
          "Select a customer whenever any balance remains outstanding.");
    }

    String saleReference = allocateSaleReference();
    UUID saleId = UUID.randomUUID();
    java.time.Instant actionTime = clock.instant();
    SaleEntity sale =
        new SaleEntity(
            saleId,
            scopedWorkspaceId,
            customer != null ? customer.getId() : null,
            normalizedRequestId,
            saleReference,
            grandTotal,
            initialPaid,
            initialPaid,
            balanceDue,
            request.dueDate());
    sale.setCreatedAt(actionTime);
    SaleEntity savedSale = saleRepository.saveAndFlush(sale);

    if (initialPaid.compareTo(BigDecimal.ZERO) > 0) {
      SalePaymentEntity initialPayment =
          new SalePaymentEntity(
              UUID.randomUUID(),
              scopedWorkspaceId,
              savedSale.getId(),
              savedSale.getCustomerId(),
              "sale-init:" + normalizedRequestId,
              SalePaymentEntity.TYPE_AT_SALE,
              initialPaid);
      initialPayment.setPaidAt(actionTime);
      salePaymentRepository.saveAndFlush(initialPayment);
    }

    List<SaleLineEntity> lineEntities = new ArrayList<>();
    List<StockMovementEntity> movementEntities = new ArrayList<>();
    int order = 0;

    for (MergedCartLine line : mergedLines.values()) {
      ProductEntity product = lockedProducts.get(line.productId());
      BigDecimal unitPrice = product.getSellingPrice().setScale(2, RoundingMode.HALF_UP);
      BigDecimal lineTotal =
          unitPrice
              .multiply(BigDecimal.valueOf(line.quantity()))
              .setScale(2, RoundingMode.UNNECESSARY);

      int balanceBefore = product.getStockOnHand();
      int balanceAfter = balanceBefore - line.quantity();
      product.setStockOnHand(balanceAfter);
      productRepository.save(product);

      lineEntities.add(
          new SaleLineEntity(
              UUID.randomUUID(),
              scopedWorkspaceId,
              savedSale.getId(),
              product.getId(),
              product.getName(),
              product.getSku(),
              unitPrice,
              line.quantity(),
              lineTotal,
              order++));

      movementEntities.add(
          new StockMovementEntity(
              UUID.randomUUID(),
              scopedWorkspaceId,
              product.getId(),
              savedSale.getId(),
              StockMovementEntity.TYPE_SALE,
              -line.quantity(),
              balanceBefore,
              balanceAfter,
              "Sale " + saleReference));
    }

    List<SaleLineEntity> savedLines = saleLineRepository.saveAll(lineEntities);
    stockMovementRepository.saveAll(movementEntities);

    return toReceipt(savedSale, customer, savedLines, List.of(), businessDate);
  }

  private SaleReceiptResponse executePaymentInTransaction(
      UUID scopedWorkspaceId,
      UUID saleId,
      String normalizedRequestId,
      BigDecimal paymentAmount,
      LocalDate businessDate) {
    Optional<SalePaymentEntity> existingPayment =
        salePaymentRepository.findByWorkspaceIdAndRequestId(scopedWorkspaceId, normalizedRequestId);
    if (existingPayment.isPresent()) {
      verifyRetryMatchesPayment(existingPayment.get(), saleId, paymentAmount);
      SaleEntity sale =
          saleRepository
              .findByIdAndWorkspaceId(saleId, scopedWorkspaceId)
              .orElseThrow(() -> new SaleNotFoundException("Sale receipt not found."));
      return toReceipt(scopedWorkspaceId, sale, businessDate);
    }

    SaleEntity sale =
        saleRepository
            .findByIdAndWorkspaceIdForUpdate(saleId, scopedWorkspaceId)
            .orElseThrow(() -> new SaleNotFoundException("Sale receipt not found."));

    if (sale.getBalanceDue().compareTo(BigDecimal.ZERO) <= 0) {
      throw new ReceiptPaymentConflictException(
          "RECEIPT_ALREADY_PAID", "This receipt is already fully paid.");
    }
    if (paymentAmount.compareTo(sale.getBalanceDue()) > 0) {
      throw new ReceiptPaymentConflictException(
          "PAYMENT_EXCEEDS_BALANCE",
          "Payment amount cannot exceed remaining balance of ₹"
              + sale.getBalanceDue().toPlainString()
              + ".");
    }

    SalePaymentEntity payment =
        new SalePaymentEntity(
            UUID.randomUUID(),
            scopedWorkspaceId,
            sale.getId(),
            sale.getCustomerId(),
            normalizedRequestId,
            SalePaymentEntity.TYPE_LATER_PAYMENT,
            paymentAmount);
    payment.setPaidAt(clock.instant());
    salePaymentRepository.saveAndFlush(payment);

    BigDecimal newAmountPaid =
        sale.getAmountPaid().add(paymentAmount).setScale(2, RoundingMode.UNNECESSARY);
    BigDecimal newBalanceDue =
        sale.getBalanceDue().subtract(paymentAmount).setScale(2, RoundingMode.UNNECESSARY);
    sale.setAmountPaid(newAmountPaid);
    sale.setBalanceDue(newBalanceDue);
    SaleEntity savedSale = saleRepository.saveAndFlush(sale);

    return toReceipt(scopedWorkspaceId, savedSale, businessDate);
  }

  private void verifyExistingSaleMatchesRequest(
      UUID scopedWorkspaceId, SaleEntity existing, ConfirmSaleRequest request) {
    if (!Objects.equals(existing.getCustomerId(), request.customerId())
        || !Objects.equals(existing.getDueDate(), request.dueDate())) {
      throw new DuplicateRequestIdConflictException(
          "This request ID was already used for a different sale.");
    }
    BigDecimal expectedInitialPaid =
        request.amountReceived() == null
            ? existing.getTotalAmount()
            : normalizeMoney(request.amountReceived(), "Amount received");
    if (existing.getInitialPaidAmount().compareTo(expectedInitialPaid) != 0) {
      throw new DuplicateRequestIdConflictException(
          "This request ID was already used with a different payment amount.");
    }

    Map<UUID, Integer> requestedQuantities = new HashMap<>();
    for (ConfirmSaleLineRequest line : request.items()) {
      requestedQuantities.merge(line.productId(), line.quantity(), Math::addExact);
    }
    List<SaleLineEntity> existingLines =
        saleLineRepository.findAllByWorkspaceIdAndSaleIdOrderByLineOrderAsc(
            scopedWorkspaceId, existing.getId());
    Map<UUID, Integer> existingQuantities = new HashMap<>();
    for (SaleLineEntity line : existingLines) {
      existingQuantities.merge(line.getProductId(), line.getQuantity(), Integer::sum);
    }
    if (!existingQuantities.equals(requestedQuantities)) {
      throw new DuplicateRequestIdConflictException(
          "This request ID was already used for different items.");
    }
  }

  private static void verifyRetryMatchesPayment(
      SalePaymentEntity existing, UUID saleId, BigDecimal paymentAmount) {
    if (!SalePaymentEntity.TYPE_LATER_PAYMENT.equals(existing.getPaymentType())
        || !existing.getSaleId().equals(saleId)
        || existing.getAmount().compareTo(paymentAmount) != 0) {
      throw new DuplicateRequestIdConflictException(
          "This request ID was already used with different payment details.");
    }
  }

  private static BigDecimal normalizeMoney(BigDecimal value, String label) {
    if (value == null) {
      throw new InvalidSalePaymentException(label + " is required.");
    }
    try {
      return value.setScale(2, RoundingMode.UNNECESSARY);
    } catch (ArithmeticException ex) {
      throw new InvalidSalePaymentException(label + " can have at most 2 decimals.");
    }
  }

  @Transactional(readOnly = true)
  public List<SaleSummaryResponse> listRecentSales(UUID workspaceId, UUID requesterId) {
    WorkspaceEntity workspace = workspaceService.requireOwnedWorkspace(workspaceId, requesterId);
    UUID scopedWorkspaceId = workspace.getId();
    LocalDate businessDate = BusinessDateUtils.today(clock);

    List<SaleEntity> sales =
        saleRepository.findTop25ByWorkspaceIdOrderByCreatedAtDesc(scopedWorkspaceId);
    if (sales.isEmpty()) {
      return List.of();
    }

    List<UUID> saleIds = sales.stream().map(SaleEntity::getId).toList();
    List<SaleLineEntity> allLines =
        saleLineRepository.findAllByWorkspaceIdAndSaleIdIn(scopedWorkspaceId, saleIds);
    Map<UUID, List<SaleLineEntity>> bySaleId = new HashMap<>();
    for (SaleLineEntity line : allLines) {
      bySaleId.computeIfAbsent(line.getSaleId(), k -> new ArrayList<>()).add(line);
    }

    Map<UUID, CustomerEntity> customersById = new HashMap<>();
    List<UUID> customerIds =
        sales.stream().map(SaleEntity::getCustomerId).filter(Objects::nonNull).distinct().toList();
    if (!customerIds.isEmpty()) {
      for (CustomerEntity c : customerRepository.findAllById(customerIds)) {
        if (c.getWorkspaceId().equals(scopedWorkspaceId)) {
          customersById.put(c.getId(), c);
        }
      }
    }

    return sales.stream()
        .map(
            sale -> {
              List<SaleLineEntity> lines = bySaleId.getOrDefault(sale.getId(), List.of());
              int totalUnits = lines.stream().mapToInt(SaleLineEntity::getQuantity).sum();
              CustomerEntity customer =
                  sale.getCustomerId() != null ? customersById.get(sale.getCustomerId()) : null;
              boolean overdue =
                  BusinessDateUtils.isOverdue(
                      sale.getBalanceDue(), sale.getDueDate(), businessDate);
              return new SaleSummaryResponse(
                  sale.getId(),
                  sale.getSaleReference(),
                  sale.getCustomerId(),
                  customer != null ? customer.getName() : null,
                  sale.getTotalAmount(),
                  sale.getInitialPaidAmount(),
                  sale.getAmountPaid(),
                  sale.getBalanceDue(),
                  sale.getDueDate(),
                  overdue,
                  lines.size(),
                  totalUnits,
                  sale.getCreatedAt());
            })
        .toList();
  }

  @Transactional(readOnly = true)
  public SaleReceiptResponse getSaleReceipt(UUID workspaceId, UUID saleId, UUID requesterId) {
    return getSaleReceipt(workspaceId, saleId, requesterId, BusinessDateUtils.today(clock));
  }

  @Transactional(readOnly = true)
  public SaleReceiptResponse getSaleReceipt(
      UUID workspaceId, UUID saleId, UUID requesterId, LocalDate businessDate) {
    WorkspaceEntity workspace = workspaceService.requireOwnedWorkspace(workspaceId, requesterId);
    UUID scopedWorkspaceId = workspace.getId();

    SaleEntity sale =
        saleRepository
            .findByIdAndWorkspaceId(saleId, scopedWorkspaceId)
            .orElseThrow(() -> new SaleNotFoundException("Sale receipt not found."));
    return toReceipt(scopedWorkspaceId, sale, businessDate);
  }

  private String allocateSaleReference() {
    Number seq =
        (Number)
            entityManager.createNativeQuery("SELECT nextval('sale_reference_seq')").getSingleResult();
    return "SALE-" + seq.longValue();
  }

  private SaleReceiptResponse toReceipt(
      UUID scopedWorkspaceId, SaleEntity sale, LocalDate businessDate) {
    List<SaleLineEntity> lines =
        saleLineRepository.findAllByWorkspaceIdAndSaleIdOrderByLineOrderAsc(
            scopedWorkspaceId, sale.getId());
    CustomerEntity customer =
        sale.getCustomerId() == null
            ? null
            : customerRepository
                .findByIdAndWorkspaceId(sale.getCustomerId(), scopedWorkspaceId)
                .orElse(null);
    List<SalePaymentEntity> laterPayments =
        salePaymentRepository
            .findAllByWorkspaceIdAndSaleIdOrderByPaidAtAscIdAsc(scopedWorkspaceId, sale.getId())
            .stream()
            .filter(p -> SalePaymentEntity.TYPE_LATER_PAYMENT.equals(p.getPaymentType()))
            .toList();
    return toReceipt(sale, customer, lines, laterPayments, businessDate);
  }

  private static SaleReceiptResponse toReceipt(
      SaleEntity sale,
      CustomerEntity customer,
      List<SaleLineEntity> lines,
      List<SalePaymentEntity> laterPayments,
      LocalDate businessDate) {
    List<SaleLineResponse> lineResponses =
        lines.stream()
            .map(
                l ->
                    new SaleLineResponse(
                        l.getId(),
                        l.getProductId(),
                        l.getProductName(),
                        l.getSku(),
                        l.getUnitPrice(),
                        l.getQuantity(),
                        l.getLineTotal()))
            .toList();
    List<SalePaymentResponse> laterPaymentResponses =
        laterPayments.stream()
            .map(
                p ->
                    new SalePaymentResponse(
                        p.getId(), p.getRequestId(), p.getPaymentType(), p.getAmount(), p.getPaidAt()))
            .toList();
    boolean overdue =
        BusinessDateUtils.isOverdue(sale.getBalanceDue(), sale.getDueDate(), businessDate);

    return new SaleReceiptResponse(
        sale.getId(),
        sale.getSaleReference(),
        sale.getRequestId(),
        sale.getCustomerId(),
        customer != null ? customer.getName() : null,
        customer != null ? customer.getPhone() : null,
        sale.getTotalAmount(),
        sale.getInitialPaidAmount(),
        sale.getAmountPaid(),
        sale.getBalanceDue(),
        sale.getDueDate(),
        overdue,
        businessDate,
        sale.getCreatedAt(),
        lineResponses,
        laterPaymentResponses);
  }

  private record MergedCartLine(UUID productId, int quantity, BigDecimal expectedUnitPrice) {}
}
