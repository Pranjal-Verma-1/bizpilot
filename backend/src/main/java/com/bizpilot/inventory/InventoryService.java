package com.bizpilot.inventory;

import com.bizpilot.inventory.InventoryDtos.AdjustStockRequest;
import com.bizpilot.inventory.InventoryDtos.AdjustStockResponse;
import com.bizpilot.inventory.InventoryDtos.CreateProductRequest;
import com.bizpilot.inventory.InventoryDtos.InventoryListResponse;
import com.bizpilot.inventory.InventoryDtos.ProductResponse;
import com.bizpilot.inventory.InventoryDtos.ProductStatus;
import com.bizpilot.inventory.InventoryDtos.StockMovementResponse;
import com.bizpilot.inventory.InventoryDtos.UpdateProductRequest;
import com.bizpilot.suppliers.SupplierEntity;
import com.bizpilot.suppliers.SupplierNotFoundException;
import com.bizpilot.suppliers.SupplierRepository;
import com.bizpilot.workspace.WorkspaceEntity;
import com.bizpilot.workspace.WorkspaceService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InventoryService {

  private final WorkspaceService workspaceService;
  private final ProductRepository productRepository;
  private final StockMovementRepository stockMovementRepository;
  private final SupplierRepository supplierRepository;

  public InventoryService(
      WorkspaceService workspaceService,
      ProductRepository productRepository,
      StockMovementRepository stockMovementRepository,
      SupplierRepository supplierRepository) {
    this.workspaceService = workspaceService;
    this.productRepository = productRepository;
    this.stockMovementRepository = stockMovementRepository;
    this.supplierRepository = supplierRepository;
  }

  @Transactional(readOnly = true)
  public InventoryListResponse listProducts(
      UUID workspaceId, UUID requesterId, String query, boolean needsAttentionOnly) {
    return listProducts(workspaceId, requesterId, query, needsAttentionOnly, null);
  }

  @Transactional(readOnly = true)
  public InventoryListResponse listProducts(
      UUID workspaceId,
      UUID requesterId,
      String query,
      boolean needsAttentionOnly,
      String supplierFilter) {
    WorkspaceEntity workspace = workspaceService.requireOwnedWorkspace(workspaceId, requesterId);
    UUID scopedWorkspaceId = workspace.getId();

    String normalizedQuery = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
    if (normalizedQuery.length() > 160) {
      throw new IllegalArgumentException("Search query must be at most 160 characters.");
    }
    String normalizedSupplierFilter = supplierFilter == null ? "" : supplierFilter.trim();
    boolean filterNoSupplier = "NONE".equalsIgnoreCase(normalizedSupplierFilter);
    UUID filterSupplierId = null;
    if (!normalizedSupplierFilter.isEmpty() && !filterNoSupplier) {
      try {
        filterSupplierId = UUID.fromString(normalizedSupplierFilter);
      } catch (IllegalArgumentException ex) {
        throw new IllegalArgumentException("Invalid supplier filter.");
      }
    }

    List<ProductEntity> allProducts =
        productRepository.findAllByWorkspaceIdOrderByNameAscCreatedAtAsc(scopedWorkspaceId);
    Map<UUID, String> supplierNamesById =
        supplierRepository.findAllByWorkspaceIdOrderByNameAscCreatedAtAsc(scopedWorkspaceId)
            .stream()
            .collect(Collectors.toMap(SupplierEntity::getId, SupplierEntity::getName));

    long totalProducts = allProducts.size();
    long needsAttentionCount =
        allProducts.stream()
            .filter(p -> p.getStockOnHand() <= p.getLowStockThreshold())
            .count();

    UUID finalFilterSupplierId = filterSupplierId;
    List<ProductResponse> filtered =
        allProducts.stream()
            .filter(
                p -> {
                  if (needsAttentionOnly && p.getStockOnHand() > p.getLowStockThreshold()) {
                    return false;
                  }
                  if (filterNoSupplier && p.getPreferredSupplierId() != null) {
                    return false;
                  }
                  if (finalFilterSupplierId != null
                      && !finalFilterSupplierId.equals(p.getPreferredSupplierId())) {
                    return false;
                  }
                  if (normalizedQuery.isEmpty()) {
                    return true;
                  }
                  return p.getName().toLowerCase(Locale.ROOT).contains(normalizedQuery)
                      || p.getSku().toLowerCase(Locale.ROOT).contains(normalizedQuery);
                })
            .map(
                p ->
                    toProductResponse(
                        p,
                        p.getPreferredSupplierId() == null
                            ? null
                            : supplierNamesById.get(p.getPreferredSupplierId())))
            .toList();

    return new InventoryListResponse(totalProducts, needsAttentionCount, filtered);
  }

  @Transactional
  public ProductResponse createProduct(
      UUID workspaceId, UUID requesterId, CreateProductRequest request) {
    WorkspaceEntity workspace = workspaceService.requireOwnedWorkspace(workspaceId, requesterId);
    UUID scopedWorkspaceId = workspace.getId();

    String trimmedName = request.name().trim();
    String trimmedSku = request.sku().trim();
    String normalizedSku = trimmedSku.toLowerCase(Locale.ROOT);
    BigDecimal normalizedPrice = request.sellingPrice().setScale(2, RoundingMode.HALF_UP);

    if (productRepository.existsByWorkspaceIdAndNormalizedSku(scopedWorkspaceId, normalizedSku)) {
      throw new DuplicateSkuException(
          "A product with SKU \"" + trimmedSku + "\" already exists in this workspace.");
    }

    SupplierEntity preferredSupplier =
        resolvePreferredSupplier(scopedWorkspaceId, request.preferredSupplierId());

    ProductEntity savedProduct;
    try {
      ProductEntity product =
          new ProductEntity(
              UUID.randomUUID(),
              scopedWorkspaceId,
              trimmedName,
              trimmedSku,
              normalizedPrice,
              request.openingStock(),
              request.lowStockThreshold(),
              preferredSupplier == null ? null : preferredSupplier.getId());
      savedProduct = productRepository.saveAndFlush(product);
    } catch (DataIntegrityViolationException ex) {
      throw new DuplicateSkuException(
          "A product with SKU \"" + trimmedSku + "\" already exists in this workspace.");
    }

    StockMovementEntity openingMovement =
        new StockMovementEntity(
            UUID.randomUUID(),
            scopedWorkspaceId,
            savedProduct.getId(),
            StockMovementEntity.TYPE_OPENING_STOCK,
            request.openingStock(),
            0,
            request.openingStock(),
            "Opening stock");
    stockMovementRepository.save(openingMovement);

    return toProductResponse(
        savedProduct, preferredSupplier == null ? null : preferredSupplier.getName());
  }

  @Transactional
  public ProductResponse updateProduct(
      UUID workspaceId, UUID productId, UUID requesterId, UpdateProductRequest request) {
    WorkspaceEntity workspace = workspaceService.requireOwnedWorkspace(workspaceId, requesterId);
    UUID scopedWorkspaceId = workspace.getId();

    ProductEntity product =
        productRepository
            .findByIdAndWorkspaceIdForUpdate(productId, scopedWorkspaceId)
            .orElseThrow(() -> new ProductNotFoundException("Product not found in this workspace."));

    String trimmedName = request.name().trim();
    String trimmedSku = request.sku().trim();
    String normalizedSku = trimmedSku.toLowerCase(Locale.ROOT);
    BigDecimal normalizedPrice = request.sellingPrice().setScale(2, RoundingMode.HALF_UP);

    if (productRepository.existsByWorkspaceIdAndNormalizedSkuExcludingId(
        scopedWorkspaceId, normalizedSku, productId)) {
      throw new DuplicateSkuException(
          "A product with SKU \"" + trimmedSku + "\" already exists in this workspace.");
    }

    SupplierEntity preferredSupplier =
        resolvePreferredSupplier(scopedWorkspaceId, request.preferredSupplierId());

    product.updateDetails(
        trimmedName,
        trimmedSku,
        normalizedPrice,
        request.lowStockThreshold(),
        preferredSupplier == null ? null : preferredSupplier.getId());

    try {
      ProductEntity saved = productRepository.saveAndFlush(product);
      return toProductResponse(
          saved, preferredSupplier == null ? null : preferredSupplier.getName());
    } catch (DataIntegrityViolationException ex) {
      throw new DuplicateSkuException(
          "A product with SKU \"" + trimmedSku + "\" already exists in this workspace.");
    }
  }

  @Transactional
  public AdjustStockResponse adjustStock(
      UUID workspaceId, UUID productId, UUID requesterId, AdjustStockRequest request) {
    WorkspaceEntity workspace = workspaceService.requireOwnedWorkspace(workspaceId, requesterId);
    UUID scopedWorkspaceId = workspace.getId();

    int delta = request.delta();
    if (delta == 0) {
      throw new InvalidStockAdjustmentException("Adjustment quantity must be nonzero.");
    }
    String trimmedReason = request.reason().trim();

    // Acquire row-level pessimistic write lock so concurrent stock adjustments serialize safely.
    ProductEntity product =
        productRepository
            .findByIdAndWorkspaceIdForUpdate(productId, scopedWorkspaceId)
            .orElseThrow(() -> new ProductNotFoundException("Product not found in this workspace."));

    int balanceBefore = product.getStockOnHand();
    long nextBalanceLong = (long) balanceBefore + delta;
    if (nextBalanceLong < 0) {
      throw new InsufficientStockException(
          "Cannot adjust stock by "
              + delta
              + ": only "
              + balanceBefore
              + " unit"
              + (balanceBefore == 1 ? "" : "s")
              + " on hand.");
    }
    if (nextBalanceLong > Integer.MAX_VALUE) {
      throw new InvalidStockAdjustmentException("Stock quantity exceeds supported limit.");
    }

    int balanceAfter = (int) nextBalanceLong;
    product.setStockOnHand(balanceAfter);
    ProductEntity savedProduct = productRepository.saveAndFlush(product);

    StockMovementEntity movement =
        new StockMovementEntity(
            UUID.randomUUID(),
            scopedWorkspaceId,
            savedProduct.getId(),
            StockMovementEntity.TYPE_ADJUSTMENT,
            delta,
            balanceBefore,
            balanceAfter,
            trimmedReason);
    StockMovementEntity savedMovement = stockMovementRepository.saveAndFlush(movement);

    String supplierName =
        savedProduct.getPreferredSupplierId() == null
            ? null
            : supplierRepository
                .findByIdAndWorkspaceId(savedProduct.getPreferredSupplierId(), scopedWorkspaceId)
                .map(SupplierEntity::getName)
                .orElse(null);

    return new AdjustStockResponse(
        toProductResponse(savedProduct, supplierName), toMovementResponse(savedMovement));
  }

  @Transactional(readOnly = true)
  public List<StockMovementResponse> listMovements(
      UUID workspaceId, UUID productId, UUID requesterId) {
    WorkspaceEntity workspace = workspaceService.requireOwnedWorkspace(workspaceId, requesterId);
    UUID scopedWorkspaceId = workspace.getId();

    productRepository
        .findByIdAndWorkspaceId(productId, scopedWorkspaceId)
        .orElseThrow(() -> new ProductNotFoundException("Product not found in this workspace."));

    return stockMovementRepository
        .findAllByWorkspaceIdAndProductIdOrderByCreatedAtDesc(scopedWorkspaceId, productId)
        .stream()
        .map(InventoryService::toMovementResponse)
        .toList();
  }

  public static ProductStatus computeStatus(int stockOnHand, int lowStockThreshold) {
    if (stockOnHand == 0) {
      return ProductStatus.OUT_OF_STOCK;
    }
    if (stockOnHand <= lowStockThreshold) {
      return ProductStatus.LOW_STOCK;
    }
    return ProductStatus.IN_STOCK;
  }

  private SupplierEntity resolvePreferredSupplier(UUID workspaceId, UUID preferredSupplierId) {
    if (preferredSupplierId == null) {
      return null;
    }
    return supplierRepository
        .findByIdAndWorkspaceId(preferredSupplierId, workspaceId)
        .orElseThrow(() -> new SupplierNotFoundException("Supplier not found in this workspace."));
  }

  private static ProductResponse toProductResponse(
      ProductEntity entity, String preferredSupplierName) {
    return new ProductResponse(
        entity.getId(),
        entity.getName(),
        entity.getSku(),
        entity.getSellingPrice(),
        entity.getStockOnHand(),
        entity.getLowStockThreshold(),
        computeStatus(entity.getStockOnHand(), entity.getLowStockThreshold()),
        entity.getPreferredSupplierId(),
        preferredSupplierName,
        entity.getCreatedAt(),
        entity.getUpdatedAt());
  }

  private static StockMovementResponse toMovementResponse(StockMovementEntity entity) {
    return new StockMovementResponse(
        entity.getId(),
        entity.getMovementType(),
        entity.getSaleId(),
        entity.getQuantityDelta(),
        entity.getBalanceBefore(),
        entity.getBalanceAfter(),
        entity.getReason(),
        entity.getCreatedAt());
  }
}
