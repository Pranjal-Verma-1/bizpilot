import { useCallback, useEffect, useId, useRef, useState, type FormEvent } from 'react';
import {
  api,
  ApiClientError,
  type ProductItem,
  type ProductStatus,
  type StockMovementItem,
  type SupplierSummaryItem,
} from '../api/client';

export interface InventoryInitialAction {
  openAdd?: boolean;
  focusProductId?: string;
  focusSku?: string;
  openHistory?: boolean;
}

interface InventorySectionProps {
  workspaceId: string;
  readOnlyDemo?: boolean;
  suppliersRefreshKey?: number;
  initialAction?: InventoryInitialAction | null;
  onInitialActionHandled?: () => void;
  onInventoryChanged?: () => void;
  onOpenSupplier?: (supplierId: string) => void;
  onCountChange: (totalProducts: number) => void;
  onSessionExpired: () => void;
}

type ActiveModal =
  | { kind: 'add' }
  | { kind: 'edit'; product: ProductItem }
  | { kind: 'adjust'; product: ProductItem }
  | null;

function formatInr(amount: number): string {
  const hasFraction = Math.round(amount * 100) % 100 !== 0;
  return `₹${amount.toLocaleString('en-IN', {
    minimumFractionDigits: hasFraction ? 2 : 0,
    maximumFractionDigits: 2,
  })}`;
}

function getStatusDisplay(status: ProductStatus): {
  label: string;
  className: string;
  icon: string;
} {
  if (status === 'OUT_OF_STOCK') {
    return { label: 'Out of stock', className: 'inv-status--out', icon: '×' };
  }
  if (status === 'LOW_STOCK') {
    return { label: 'Low stock', className: 'inv-status--low', icon: '!' };
  }
  return { label: 'In stock', className: 'inv-status--ok', icon: '✓' };
}

function deriveClientStatus(stock: number, threshold: number): ProductStatus {
  if (stock === 0) return 'OUT_OF_STOCK';
  if (stock <= threshold) return 'LOW_STOCK';
  return 'IN_STOCK';
}

export function InventorySection({
  workspaceId,
  readOnlyDemo = false,
  suppliersRefreshKey = 0,
  initialAction,
  onInitialActionHandled,
  onInventoryChanged,
  onOpenSupplier,
  onCountChange,
  onSessionExpired,
}: InventorySectionProps) {
  const [products, setProducts] = useState<ProductItem[]>([]);
  const [suppliers, setSuppliers] = useState<SupplierSummaryItem[]>([]);
  const [totalProducts, setTotalProducts] = useState(0);
  const [needsAttentionCount, setNeedsAttentionCount] = useState(0);
  const [searchQuery, setSearchQuery] = useState('');
  const [attentionOnly, setAttentionOnly] = useState(false);
  const [supplierFilter, setSupplierFilter] = useState('');
  const [highlightedProductId, setHighlightedProductId] = useState<string | null>(null);
  const [isLoading, setIsLoading] = useState(true);
  const [listError, setListError] = useState('');
  const [liveStatus, setLiveStatus] = useState('');

  // History expansion per product
  const [expandedHistoryId, setExpandedHistoryId] = useState<string | null>(null);
  const [movementsByProduct, setMovementsByProduct] = useState<
    Record<string, StockMovementItem[]>
  >({});
  const [historyLoadingId, setHistoryLoadingId] = useState<string | null>(null);

  // Modal state
  const [activeModal, setActiveModal] = useState<ActiveModal>(null);
  const [modalError, setModalError] = useState('');
  const [isSaving, setIsSaving] = useState(false);

  // Add / Edit form fields
  const [formName, setFormName] = useState('');
  const [formSku, setFormSku] = useState('');
  const [formPrice, setFormPrice] = useState('');
  const [formOpeningStock, setFormOpeningStock] = useState('0');
  const [formThreshold, setFormThreshold] = useState('10');
  const [formSupplierId, setFormSupplierId] = useState('');

  // Adjust form fields
  const [adjustDelta, setAdjustDelta] = useState('');
  const [adjustReason, setAdjustReason] = useState('');

  const dialogRef = useRef<HTMLDialogElement>(null);
  const searchId = useId();
  const supplierFilterId = useId();
  const nameInputId = useId();
  const skuInputId = useId();
  const priceInputId = useId();
  const stockInputId = useId();
  const thresholdInputId = useId();
  const supplierInputId = useId();
  const deltaInputId = useId();
  const reasonInputId = useId();

  const loadSuppliers = useCallback(async () => {
    try {
      const list = await api.listSuppliers(workspaceId);
      setSuppliers(list);
    } catch (err) {
      if (err instanceof ApiClientError && err.status === 401) {
        onSessionExpired();
      }
    }
  }, [workspaceId, onSessionExpired]);

  useEffect(() => {
    void loadSuppliers();
  }, [loadSuppliers, suppliersRefreshKey]);

  const loadInventory = useCallback(
    async (query: string, attention: boolean, supplier: string) => {
      setIsLoading(true);
      setListError('');
      try {
        const res = await api.listProducts(workspaceId, {
          q: query,
          attentionOnly: attention,
          supplierId: supplier || undefined,
        });
        setProducts(res.products);
        setTotalProducts(res.totalProducts);
        setNeedsAttentionCount(res.needsAttentionCount);
        onCountChange(res.totalProducts);
      } catch (err) {
        if (err instanceof ApiClientError && err.status === 401) {
          onSessionExpired();
          return;
        }
        setListError(err instanceof ApiClientError ? err.message : 'Unable to load inventory.');
      } finally {
        setIsLoading(false);
      }
    },
    [workspaceId, onCountChange, onSessionExpired],
  );

  useEffect(() => {
    const timer = window.setTimeout(() => {
      loadInventory(searchQuery, attentionOnly, supplierFilter);
    }, 120);
    return () => window.clearTimeout(timer);
  }, [searchQuery, attentionOnly, supplierFilter, loadInventory]);

  useEffect(() => {
    const dialog = dialogRef.current;
    if (!dialog) return;
    if (activeModal && !dialog.open) {
      dialog.showModal();
    } else if (!activeModal && dialog.open) {
      dialog.close();
    }
  }, [activeModal]);

  useEffect(() => {
    if (!initialAction) return;
    if (initialAction.openAdd) {
      setModalError('');
      setFormName('');
      setFormSku('');
      setFormPrice('');
      setFormOpeningStock('0');
      setFormThreshold('10');
      setFormSupplierId('');
      setActiveModal({ kind: 'add' });
    } else if (initialAction.focusProductId) {
      setAttentionOnly(false);
      setSupplierFilter('');
      setSearchQuery(initialAction.focusSku ?? '');
      setHighlightedProductId(initialAction.focusProductId);
      if (initialAction.openHistory) {
        setExpandedHistoryId(initialAction.focusProductId);
        void fetchMovements(initialAction.focusProductId);
      }
    }
    onInitialActionHandled?.();
  }, [initialAction, onInitialActionHandled]);

  async function fetchMovements(productId: string) {
    setHistoryLoadingId(productId);
    try {
      const list = await api.listMovements(workspaceId, productId);
      setMovementsByProduct((prev) => ({ ...prev, [productId]: list }));
    } catch (err) {
      if (err instanceof ApiClientError && err.status === 401) {
        onSessionExpired();
      }
    } finally {
      setHistoryLoadingId(null);
    }
  }

  function handleToggleHistory(productId: string) {
    if (expandedHistoryId === productId) {
      setExpandedHistoryId(null);
      return;
    }
    setExpandedHistoryId(productId);
    fetchMovements(productId);
  }

  function openAddModal() {
    if (readOnlyDemo) return;
    setModalError('');
    setFormName('');
    setFormSku('');
    setFormPrice('');
    setFormOpeningStock('0');
    setFormThreshold('10');
    setFormSupplierId('');
    setActiveModal({ kind: 'add' });
  }

  function openEditModal(product: ProductItem) {
    if (readOnlyDemo) return;
    setModalError('');
    setFormName(product.name);
    setFormSku(product.sku);
    setFormPrice(String(product.sellingPrice));
    setFormThreshold(String(product.lowStockThreshold));
    setFormSupplierId(product.preferredSupplierId ?? '');
    setActiveModal({ kind: 'edit', product });
  }

  function openAdjustModal(product: ProductItem) {
    if (readOnlyDemo) return;
    setModalError('');
    setAdjustDelta('');
    setAdjustReason('');
    setActiveModal({ kind: 'adjust', product });
  }

  function closeModal() {
    setActiveModal(null);
    setModalError('');
  }

  async function handleSaveProduct(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!activeModal || isSaving) return;
    setModalError('');

    const parsedPrice = Number(formPrice);
    const parsedThreshold = Number(formThreshold);
    if (!Number.isFinite(parsedPrice) || parsedPrice < 0) {
      setModalError('Enter a non-negative selling price.');
      return;
    }
    if (!Number.isInteger(parsedThreshold) || parsedThreshold < 0) {
      setModalError('Low-stock threshold must be a whole number of 0 or more.');
      return;
    }

    if (activeModal.kind === 'add') {
      const parsedOpening = Number(formOpeningStock);
      if (!Number.isInteger(parsedOpening) || parsedOpening < 0) {
        setModalError('Opening stock must be a whole number of 0 or more.');
        return;
      }

      setIsSaving(true);
      try {
        const created = await api.createProduct(workspaceId, {
          name: formName.trim(),
          sku: formSku.trim(),
          sellingPrice: parsedPrice,
          openingStock: parsedOpening,
          lowStockThreshold: parsedThreshold,
          preferredSupplierId: formSupplierId || null,
        });
        closeModal();
        await loadInventory(searchQuery, attentionOnly, supplierFilter);
        onInventoryChanged?.();
        setLiveStatus(`Added ${created.name} (${created.sku}) with ${created.stockOnHand} units.`);
      } catch (err) {
        if (err instanceof ApiClientError && err.status === 401) {
          closeModal();
          onSessionExpired();
          return;
        }
        setModalError(err instanceof ApiClientError ? err.message : 'Unable to add product.');
      } finally {
        setIsSaving(false);
      }
      return;
    }

    if (activeModal.kind === 'edit') {
      setIsSaving(true);
      try {
        const updated = await api.updateProduct(workspaceId, activeModal.product.id, {
          name: formName.trim(),
          sku: formSku.trim(),
          sellingPrice: parsedPrice,
          lowStockThreshold: parsedThreshold,
          preferredSupplierId: formSupplierId || null,
        });
        closeModal();
        await loadInventory(searchQuery, attentionOnly, supplierFilter);
        onInventoryChanged?.();
        setLiveStatus(`Updated ${updated.name} details.`);
      } catch (err) {
        if (err instanceof ApiClientError && err.status === 401) {
          closeModal();
          onSessionExpired();
          return;
        }
        setModalError(err instanceof ApiClientError ? err.message : 'Unable to update product.');
      } finally {
        setIsSaving(false);
      }
    }
  }

  async function handleConfirmAdjustment(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (activeModal?.kind !== 'adjust' || isSaving) return;
    setModalError('');

    const parsedDelta = Number(adjustDelta);
    if (!Number.isInteger(parsedDelta) || parsedDelta === 0) {
      setModalError('Enter a nonzero whole number change (for example, -2 or 5).');
      return;
    }

    const resulting = activeModal.product.stockOnHand + parsedDelta;
    if (resulting < 0) {
      setModalError(
        `Cannot adjust by ${parsedDelta}: only ${activeModal.product.stockOnHand} unit${
          activeModal.product.stockOnHand === 1 ? '' : 's'
        } on hand.`,
      );
      return;
    }

    setIsSaving(true);
    try {
      const result = await api.adjustStock(workspaceId, activeModal.product.id, {
        delta: parsedDelta,
        reason: adjustReason.trim(),
      });
      const adjustedId = result.product.id;
      closeModal();
      await loadInventory(searchQuery, attentionOnly, supplierFilter);
      onInventoryChanged?.();
      setExpandedHistoryId(adjustedId);
      await fetchMovements(adjustedId);
      setLiveStatus(
        `Stock updated for ${result.product.name}: ${result.movement.balanceBefore} to ${result.product.stockOnHand} units.`,
      );
    } catch (err) {
      if (err instanceof ApiClientError && err.status === 401) {
        closeModal();
        onSessionExpired();
        return;
      }
      setModalError(err instanceof ApiClientError ? err.message : 'Unable to adjust stock.');
    } finally {
      setIsSaving(false);
    }
  }

  // Live preview values for Adjust Stock dialog
  const adjustProduct = activeModal?.kind === 'adjust' ? activeModal.product : null;
  const parsedPreviewDelta =
    adjustDelta.trim() !== '' && Number.isInteger(Number(adjustDelta)) ? Number(adjustDelta) : null;
  const previewResult =
    adjustProduct && parsedPreviewDelta !== null
      ? adjustProduct.stockOnHand + parsedPreviewDelta
      : null;

  return (
    <section className="inventory-panel" aria-labelledby="inventory-heading">
      <div className="inventory-header">
        <div>
          <h2 id="inventory-heading" className="inventory-heading">
            Inventory
          </h2>
          <p className="inventory-sub">
            {totalProducts === 0
              ? 'No items added yet.'
              : `${totalProducts} distinct ${totalProducts === 1 ? 'product' : 'products'} · ${needsAttentionCount} needing attention`}
          </p>
        </div>

        <button
          type="button"
          className="pill-cta inv-add-btn"
          onClick={openAddModal}
          disabled={readOnlyDemo}
          title={readOnlyDemo ? 'Demo mode is read-only' : undefined}
        >
          Add product
        </button>
      </div>

      <search className="inventory-toolbar">
        <div className="inv-search-field">
          <label htmlFor={searchId} className="visually-hidden">
            Search products by name or SKU
          </label>
          <input
            id={searchId}
            type="search"
            className="inv-search-input"
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            placeholder="Search by product name or SKU"
          />
        </div>

        <button
          type="button"
          className={`inv-filter-btn ${attentionOnly ? 'inv-filter-btn--active' : ''}`}
          aria-pressed={attentionOnly}
          onClick={() => setAttentionOnly((prev) => !prev)}
        >
          <span>Needs attention</span>
          <span className="inv-filter-count tabular">{needsAttentionCount}</span>
        </button>

        <div className="inv-supplier-filter-wrap">
          <label htmlFor={supplierFilterId} className="visually-hidden">
            Filter by preferred supplier
          </label>
          <select
            id={supplierFilterId}
            className="inv-supplier-select"
            value={supplierFilter}
            onChange={(e) => setSupplierFilter(e.target.value)}
            aria-label="Filter by supplier"
          >
            <option value="">All suppliers</option>
            <option value="NONE">No supplier assigned</option>
            {suppliers.map((s) => (
              <option key={s.id} value={s.id}>
                {s.name}
                {s.contactPerson ? ` (${s.contactPerson})` : ''}
              </option>
            ))}
          </select>
        </div>
      </search>

      {listError && (
        <div className="form-alert form-alert--error" role="alert">
          <p>{listError}</p>
        </div>
      )}

      {isLoading ? (
        <p className="inventory-empty-copy">Loading inventory…</p>
      ) : products.length === 0 ? (
        <div className="inventory-empty-box">
          {totalProducts === 0 ? (
            <>
              <h3 className="inventory-empty-title">Start your shop inventory</h3>
              <p className="inventory-empty-copy">
                Add your first product with its SKU, selling price, opening stock, and low-stock
                threshold.
              </p>
              <button type="button" className="pill-cta" onClick={openAddModal}>
                Add product
              </button>
            </>
          ) : (
            <>
              <h3 className="inventory-empty-title">No matching products</h3>
              <p className="inventory-empty-copy">
                Try another search term or clear the Needs attention filter.
              </p>
              <button
                type="button"
                className="pill-cta pill-cta--outline"
                onClick={() => {
                  setSearchQuery('');
                  setAttentionOnly(false);
                }}
              >
                Clear filters
              </button>
            </>
          )}
        </div>
      ) : (
        <ul className="inventory-list">
          {products.map((product) => {
            const statusInfo = getStatusDisplay(product.status);
            const isExpanded = expandedHistoryId === product.id;
            const movements = movementsByProduct[product.id] ?? [];

            return (
              <li
                key={product.id}
                className={`inventory-card ${
                  highlightedProductId === product.id ? 'inventory-card--focused' : ''
                }`}
              >
                <div className="inventory-card-main">
                  <div className="inventory-card-identity">
                    <div className="inventory-title-row">
                      <h3 className="inventory-product-name">{product.name}</h3>
                      <span className={`inv-status-pill ${statusInfo.className}`}>
                        <span aria-hidden="true">{statusInfo.icon}</span>
                        <span>{statusInfo.label}</span>
                      </span>
                    </div>
                    <p className="inventory-sku-line">
                      SKU: <span className="tabular">{product.sku}</span>
                      {' · '}
                      {product.preferredSupplierId && product.preferredSupplierName ? (
                        onOpenSupplier ? (
                          <button
                            type="button"
                            className="inv-supplier-link"
                            onClick={() => onOpenSupplier(product.preferredSupplierId!)}
                          >
                            Supplier: {product.preferredSupplierName}
                          </button>
                        ) : (
                          <span>Supplier: {product.preferredSupplierName}</span>
                        )
                      ) : (
                        <span className="muted">No supplier assigned</span>
                      )}
                    </p>
                  </div>

                  <div className="inventory-metrics">
                    <div className="inventory-metric">
                      <span className="inventory-metric-label">Price</span>
                      <span className="inventory-metric-value tabular">
                        {formatInr(product.sellingPrice)}
                      </span>
                    </div>
                    <div className="inventory-metric">
                      <span className="inventory-metric-label">Stock on hand</span>
                      <span className="inventory-metric-value tabular">
                        {product.stockOnHand} {product.stockOnHand === 1 ? 'unit' : 'units'}
                      </span>
                    </div>
                    <div className="inventory-metric">
                      <span className="inventory-metric-label">Threshold</span>
                      <span className="inventory-metric-value tabular">
                        {product.lowStockThreshold}
                      </span>
                    </div>
                  </div>

                  <div className="inventory-card-actions">
                    <button
                      type="button"
                      className="inv-action-btn inv-action-btn--primary"
                      onClick={() => openAdjustModal(product)}
                      disabled={readOnlyDemo}
                      title={readOnlyDemo ? 'Demo mode is read-only' : undefined}
                    >
                      Adjust stock
                    </button>
                    <button
                      type="button"
                      className="inv-action-btn"
                      onClick={() => openEditModal(product)}
                      disabled={readOnlyDemo}
                      title={readOnlyDemo ? 'Demo mode is read-only' : undefined}
                    >
                      Edit
                    </button>
                    <button
                      type="button"
                      className="inv-action-btn"
                      aria-expanded={isExpanded}
                      onClick={() => handleToggleHistory(product.id)}
                    >
                      {isExpanded ? 'Hide history' : 'History'}
                    </button>
                  </div>
                </div>

                {isExpanded && (
                  <div className="inventory-history" aria-label={`Stock history for ${product.name}`}>
                    <h4 className="inventory-history-title">Stock movement history</h4>
                    {historyLoadingId === product.id && movements.length === 0 ? (
                      <p className="inventory-history-empty">Loading movements…</p>
                    ) : movements.length === 0 ? (
                      <p className="inventory-history-empty">No stock movements recorded yet.</p>
                    ) : (
                      <ol className="inventory-history-list">
                        {movements.map((move) => {
                          const signed =
                            move.quantityDelta > 0
                              ? `+${move.quantityDelta}`
                              : `${move.quantityDelta}`;
                          return (
                            <li key={move.id} className="inventory-history-item">
                              <span
                                className={`history-delta tabular ${
                                  move.quantityDelta < 0
                                    ? 'history-delta--down'
                                    : 'history-delta--up'
                                }`}
                              >
                                {signed}
                              </span>
                              <span className="history-reason">{move.reason}</span>
                              <span className="history-balance tabular">
                                {move.balanceBefore} &rarr; {move.balanceAfter} units
                              </span>
                            </li>
                          );
                        })}
                      </ol>
                    )}
                  </div>
                )}
              </li>
            );
          })}
        </ul>
      )}

      <p className="visually-hidden" role="status" aria-live="polite" aria-atomic="true">
        {liveStatus}
      </p>

      <dialog
        ref={dialogRef}
        className="biz-dialog"
        aria-labelledby="biz-dialog-title"
        onCancel={(e) => {
          e.preventDefault();
          closeModal();
        }}
      >
        {activeModal && (activeModal.kind === 'add' || activeModal.kind === 'edit') && (
          <form className="dialog-form" onSubmit={handleSaveProduct}>
            <div className="dialog-header">
              <h3 id="biz-dialog-title" className="dialog-title">
                {activeModal.kind === 'add' ? 'Add product' : 'Edit product'}
              </h3>
              <button
                type="button"
                className="dialog-close"
                aria-label="Close dialog"
                onClick={closeModal}
              >
                &times;
              </button>
            </div>

            {activeModal.kind === 'edit' && (
              <p className="dialog-note">
                Editing product details leaves current stock on hand (
                <strong className="tabular">{activeModal.product.stockOnHand} units</strong>)
                untouched.
              </p>
            )}

            {modalError && (
              <div className="form-alert form-alert--error" role="alert">
                <p>{modalError}</p>
              </div>
            )}

            <div className="dialog-fields">
              <div className="form-field">
                <label htmlFor={nameInputId}>Product name</label>
                <input
                  id={nameInputId}
                  name="name"
                  type="text"
                  required
                  maxLength={160}
                  value={formName}
                  onChange={(e) => setFormName(e.target.value)}
                  placeholder="e.g. A5 notebook"
                />
              </div>

              <div className="form-field-row">
                <div className="form-field">
                  <label htmlFor={skuInputId}>SKU</label>
                  <input
                    id={skuInputId}
                    name="sku"
                    type="text"
                    required
                    maxLength={64}
                    value={formSku}
                    onChange={(e) => setFormSku(e.target.value)}
                    placeholder="e.g. NB-A5"
                  />
                </div>

                <div className="form-field">
                  <label htmlFor={priceInputId}>Selling price (INR)</label>
                  <input
                    id={priceInputId}
                    name="sellingPrice"
                    type="number"
                    step="0.01"
                    min="0"
                    required
                    value={formPrice}
                    onChange={(e) => setFormPrice(e.target.value)}
                    placeholder="200"
                  />
                </div>
              </div>

              <div className="form-field-row">
                {activeModal.kind === 'add' && (
                  <div className="form-field">
                    <label htmlFor={stockInputId}>Opening stock</label>
                    <input
                      id={stockInputId}
                      name="openingStock"
                      type="number"
                      step="1"
                      min="0"
                      required
                      value={formOpeningStock}
                      onChange={(e) => setFormOpeningStock(e.target.value)}
                    />
                  </div>
                )}

                <div className="form-field">
                  <label htmlFor={thresholdInputId}>Low-stock threshold</label>
                  <input
                    id={thresholdInputId}
                    name="lowStockThreshold"
                    type="number"
                    step="1"
                    min="0"
                    required
                    value={formThreshold}
                    onChange={(e) => setFormThreshold(e.target.value)}
                  />
                </div>
              </div>

              <div className="form-field">
                <label htmlFor={supplierInputId}>Preferred supplier (optional)</label>
                <select
                  id={supplierInputId}
                  name="preferredSupplierId"
                  value={formSupplierId}
                  onChange={(e) => setFormSupplierId(e.target.value)}
                >
                  <option value="">No supplier assigned</option>
                  {suppliers.map((s) => (
                    <option key={s.id} value={s.id}>
                      {s.name}
                      {s.contactPerson ? ` (${s.contactPerson})` : s.phone ? ` (${s.phone})` : ''}
                    </option>
                  ))}
                </select>
              </div>
            </div>

            <div className="dialog-actions">
              <button
                type="button"
                className="pill-cta pill-cta--outline"
                onClick={closeModal}
                disabled={isSaving}
              >
                Cancel
              </button>
              <button type="submit" className="pill-cta" disabled={isSaving}>
                {isSaving
                  ? 'Saving…'
                  : activeModal.kind === 'add'
                    ? 'Save product'
                    : 'Save changes'}
              </button>
            </div>
          </form>
        )}

        {activeModal?.kind === 'adjust' && adjustProduct && (
          <form className="dialog-form" onSubmit={handleConfirmAdjustment}>
            <div className="dialog-header">
              <h3 id="biz-dialog-title" className="dialog-title">
                Adjust stock — {adjustProduct.name}
              </h3>
              <button
                type="button"
                className="dialog-close"
                aria-label="Close dialog"
                onClick={closeModal}
              >
                &times;
              </button>
            </div>

            {modalError && (
              <div className="form-alert form-alert--error" role="alert">
                <p>{modalError}</p>
              </div>
            )}

            <div className="adjust-summary-grid">
              <div className="adjust-stat">
                <span className="adjust-stat-label">Current quantity</span>
                <strong className="adjust-stat-value tabular">
                  {adjustProduct.stockOnHand} units
                </strong>
              </div>
              <div className="adjust-stat">
                <span className="adjust-stat-label">Proposed change</span>
                <strong className="adjust-stat-value tabular">
                  {parsedPreviewDelta === null
                    ? '—'
                    : parsedPreviewDelta > 0
                      ? `+${parsedPreviewDelta}`
                      : `${parsedPreviewDelta}`}
                </strong>
              </div>
              <div className="adjust-stat">
                <span className="adjust-stat-label">Resulting quantity</span>
                <strong
                  className={`adjust-stat-value tabular ${
                    previewResult !== null && previewResult < 0 ? 'adjust-stat-value--error' : ''
                  }`}
                >
                  {previewResult === null
                    ? '—'
                    : previewResult < 0
                      ? `${previewResult} (invalid)`
                      : `${previewResult} ${previewResult === 1 ? 'unit' : 'units'} · ${
                          getStatusDisplay(
                            deriveClientStatus(previewResult, adjustProduct.lowStockThreshold),
                          ).label
                        }`}
                </strong>
              </div>
            </div>

            <div className="dialog-fields">
              <div className="form-field">
                <label htmlFor={deltaInputId}>Quantity change (use negative to deduct)</label>
                <input
                  id={deltaInputId}
                  name="delta"
                  type="number"
                  step="1"
                  required
                  value={adjustDelta}
                  onChange={(e) => setAdjustDelta(e.target.value)}
                  placeholder="e.g. -2 or 5"
                />
              </div>

              <div className="form-field">
                <label htmlFor={reasonInputId}>Reason</label>
                <input
                  id={reasonInputId}
                  name="reason"
                  type="text"
                  required
                  maxLength={200}
                  value={adjustReason}
                  onChange={(e) => setAdjustReason(e.target.value)}
                  placeholder="e.g. Damaged covers"
                />
              </div>
            </div>

            <div className="dialog-actions">
              <button
                type="button"
                className="pill-cta pill-cta--outline"
                onClick={closeModal}
                disabled={isSaving}
              >
                Cancel
              </button>
              <button type="submit" className="pill-cta" disabled={isSaving}>
                {isSaving ? 'Recording…' : 'Confirm adjustment'}
              </button>
            </div>
          </form>
        )}
      </dialog>
    </section>
  );
}
