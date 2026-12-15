import { useCallback, useEffect, useId, useRef, useState } from 'react';
import {
  api,
  ApiClientError,
  type CustomerSummaryItem,
  type InsufficientStockDetails,
  type InsufficientStockItem,
  type PriceChangedDetails,
  type ProductItem,
  type SaleReceiptResponse,
  type SaleSummaryResponse,
} from '../api/client';

interface SalesSectionProps {
  workspaceId: string;
  businessName: string;
  readOnlyDemo?: boolean;
  initialReceiptId?: string | null;
  onReceiptOpened?: () => void;
  onNavigateToCustomers?: (customerId?: string | null) => void;
  onSaleCompleted: () => void;
  onSessionExpired: () => void;
}

interface CartLine {
  productId: string;
  name: string;
  sku: string;
  unitPrice: number;
  quantity: number;
  knownStock: number;
}

function formatInr(amount: number): string {
  const hasFraction = Math.round(amount * 100) % 100 !== 0;
  return `₹${amount.toLocaleString('en-IN', {
    minimumFractionDigits: hasFraction ? 2 : 0,
    maximumFractionDigits: 2,
  })}`;
}

function formatDateYmd(ymd: string): string {
  const parts = ymd.split('-').map(Number);
  if (parts.length !== 3 || parts.some(Number.isNaN)) return ymd;
  const date = new Date(Date.UTC(parts[0], parts[1] - 1, parts[2], 12, 0, 0));
  return date.toLocaleDateString('en-IN', {
    dateStyle: 'medium',
    timeZone: 'Asia/Kolkata',
  });
}

function formatTimestamp(iso: string): string {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return iso;
  return date.toLocaleString('en-IN', {
    dateStyle: 'medium',
    timeStyle: 'short',
    timeZone: 'Asia/Kolkata',
  });
}

function getKolkataDateOffset(days: number): string {
  const istNowParts = new Intl.DateTimeFormat('en-CA', {
    timeZone: 'Asia/Kolkata',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  }).formatToParts(new Date());
  const y = Number(istNowParts.find((p) => p.type === 'year')?.value);
  const m = Number(istNowParts.find((p) => p.type === 'month')?.value);
  const d = Number(istNowParts.find((p) => p.type === 'day')?.value);
  const baseUtc = new Date(Date.UTC(y, m - 1, d + days, 12, 0, 0));
  return baseUtc.toISOString().slice(0, 10);
}

function round2(n: number): number {
  return Math.round(n * 100) / 100;
}

function newRequestId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `req-${Date.now()}-${Math.random().toString(16).slice(2)}`;
}

export function SalesSection({
  workspaceId,
  businessName,
  readOnlyDemo = false,
  initialReceiptId,
  onReceiptOpened,
  onNavigateToCustomers,
  onSaleCompleted,
  onSessionExpired,
}: SalesSectionProps) {
  const [showBuilder, setShowBuilder] = useState(false);
  const [searchQuery, setSearchQuery] = useState('');
  const [catalog, setCatalog] = useState<ProductItem[]>([]);
  const [catalogLoading, setCatalogLoading] = useState(false);

  const [customers, setCustomers] = useState<CustomerSummaryItem[]>([]);
  const [customersLoading, setCustomersLoading] = useState(false);

  const [cart, setCart] = useState<CartLine[]>([]);
  const [checkoutMode, setCheckoutMode] = useState<'paid' | 'credit'>('paid');
  const [selectedCustomerId, setSelectedCustomerId] = useState('');
  const [amountReceivedInput, setAmountReceivedInput] = useState('0');
  const [dueDateInput, setDueDateInput] = useState('');

  const [saleError, setSaleError] = useState('');
  const [priceNotice, setPriceNotice] = useState('');
  const [insufficientByProduct, setInsufficientByProduct] = useState<
    Record<string, InsufficientStockItem>
  >({});
  const [isConfirming, setIsConfirming] = useState(false);

  const [activeReceipt, setActiveReceipt] = useState<SaleReceiptResponse | null>(null);
  const [recentSales, setRecentSales] = useState<SaleSummaryResponse[]>([]);
  const [recentLoading, setRecentLoading] = useState(true);
  const [receiptLoadingId, setReceiptLoadingId] = useState<string | null>(null);
  const [liveStatus, setLiveStatus] = useState('');

  const confirmRequestIdRef = useRef<string>(newRequestId());
  const searchInputRef = useRef<HTMLInputElement>(null);
  const searchInputId = useId();
  const customerSelectId = useId();
  const amountReceivedId = useId();
  const dueDateId = useId();

  const loadRecentSales = useCallback(async () => {
    setRecentLoading(true);
    try {
      const list = await api.listRecentSales(workspaceId);
      setRecentSales(list);
    } catch (err) {
      if (err instanceof ApiClientError && err.status === 401) {
        onSessionExpired();
      }
    } finally {
      setRecentLoading(false);
    }
  }, [workspaceId, onSessionExpired]);

  const loadCatalog = useCallback(
    async (query: string) => {
      setCatalogLoading(true);
      try {
        const res = await api.listProducts(workspaceId, { q: query });
        setCatalog(res.products);
      } catch (err) {
        if (err instanceof ApiClientError && err.status === 401) {
          onSessionExpired();
        }
      } finally {
        setCatalogLoading(false);
      }
    },
    [workspaceId, onSessionExpired, receiptLoadingId],
  );

  const loadCustomers = useCallback(async () => {
    setCustomersLoading(true);
    try {
      const list = await api.listCustomers(workspaceId);
      setCustomers(list);
    } catch (err) {
      if (err instanceof ApiClientError && err.status === 401) {
        onSessionExpired();
      }
    } finally {
      setCustomersLoading(false);
    }
  }, [workspaceId, onSessionExpired]);

  const handleOpenReceipt = useCallback(
    async (saleId: string) => {
      if (receiptLoadingId !== null) return;
      setReceiptLoadingId(saleId);
      setSaleError('');
      try {
        const receipt = await api.getSaleReceipt(workspaceId, saleId);
        setActiveReceipt(receipt);
        setShowBuilder(false);
      } catch (err) {
        if (err instanceof ApiClientError && err.status === 401) {
          onSessionExpired();
          return;
        }
        setSaleError(err instanceof ApiClientError ? err.message : 'Unable to load receipt.');
      } finally {
        setReceiptLoadingId(null);
      }
    },
    [workspaceId, onSessionExpired, receiptLoadingId],
  );

  useEffect(() => {
    loadRecentSales();
  }, [loadRecentSales]);

  useEffect(() => {
    if (!initialReceiptId) return;
    handleOpenReceipt(initialReceiptId).finally(() => {
      onReceiptOpened?.();
    });
  }, [initialReceiptId, handleOpenReceipt, onReceiptOpened]);

  useEffect(() => {
    if (!showBuilder) return;
    const timer = window.setTimeout(() => {
      loadCatalog(searchQuery);
    }, 100);
    return () => window.clearTimeout(timer);
  }, [showBuilder, searchQuery, loadCatalog]);

  useEffect(() => {
    if (!showBuilder) return;
    loadCustomers();
  }, [showBuilder, loadCustomers]);

  function resetAttemptId() {
    confirmRequestIdRef.current = newRequestId();
  }

  function handleOpenNewSale() {
    if (readOnlyDemo) return;
    setActiveReceipt(null);
    setShowBuilder(true);
    setCheckoutMode('paid');
    setSelectedCustomerId('');
    setAmountReceivedInput('0');
    setDueDateInput('');
    setSaleError('');
    setPriceNotice('');
    setInsufficientByProduct({});
    resetAttemptId();
    window.setTimeout(() => searchInputRef.current?.focus(), 0);
  }

  function handleAddToCart(product: ProductItem) {
    setSaleError('');
    setPriceNotice('');
    setInsufficientByProduct({});
    resetAttemptId();

    setCart((prev) => {
      const existing = prev.find((line) => line.productId === product.id);
      if (existing) {
        return prev.map((line) =>
          line.productId === product.id
            ? {
                ...line,
                quantity: line.quantity + 1,
                unitPrice: product.sellingPrice,
                knownStock: product.stockOnHand,
              }
            : line,
        );
      }
      return [
        ...prev,
        {
          productId: product.id,
          name: product.name,
          sku: product.sku,
          unitPrice: product.sellingPrice,
          quantity: 1,
          knownStock: product.stockOnHand,
        },
      ];
    });
  }

  function handleSetQuantity(productId: string, nextQty: number) {
    setSaleError('');
    setPriceNotice('');
    setInsufficientByProduct((prev) => {
      if (!prev[productId]) return prev;
      const copy = { ...prev };
      delete copy[productId];
      return copy;
    });
    resetAttemptId();

    if (!Number.isFinite(nextQty) || nextQty < 1) {
      setCart((prev) => prev.filter((line) => line.productId !== productId));
      return;
    }

    const wholeQty = Math.floor(nextQty);
    setCart((prev) =>
      prev.map((line) => (line.productId === productId ? { ...line, quantity: wholeQty } : line)),
    );
  }

  function handleRemoveLine(productId: string) {
    setSaleError('');
    setPriceNotice('');
    setInsufficientByProduct({});
    resetAttemptId();
    setCart((prev) => prev.filter((line) => line.productId !== productId));
  }

  function handleCheckoutModeChange(mode: 'paid' | 'credit') {
    setCheckoutMode(mode);
    setSaleError('');
    resetAttemptId();
    if (mode === 'credit' && amountReceivedInput.trim() === '') {
      setAmountReceivedInput('0');
    }
  }

  const grandTotal = round2(
    cart.reduce((sum, line) => sum + line.unitPrice * line.quantity, 0),
  );

  const parsedCreditReceived = Number(amountReceivedInput);
  const creditAmountValid =
    amountReceivedInput.trim() !== '' &&
    Number.isFinite(parsedCreditReceived) &&
    parsedCreditReceived >= 0 &&
    parsedCreditReceived <= grandTotal &&
    Math.round(parsedCreditReceived * 100) === Math.round(Number(parsedCreditReceived.toFixed(2)) * 100);

  const effectiveReceived =
    checkoutMode === 'paid' ? grandTotal : creditAmountValid ? round2(parsedCreditReceived) : 0;
  const remainingBalance =
    checkoutMode === 'paid'
      ? 0
      : creditAmountValid
        ? round2(grandTotal - effectiveReceived)
        : grandTotal;

  const selectedCustomer = customers.find((c) => c.id === selectedCustomerId) ?? null;

  async function handleConfirmSale() {
    if (cart.length === 0 || isConfirming) return;
    setSaleError('');
    setPriceNotice('');
    setInsufficientByProduct({});

    if (checkoutMode === 'credit') {
      if (!creditAmountValid) {
        setSaleError(
          `Enter an amount received between ₹0 and ${formatInr(grandTotal)} (up to 2 decimals).`,
        );
        return;
      }
      if (remainingBalance > 0 && !selectedCustomerId) {
        setSaleError('Select a customer whenever any balance remains outstanding.');
        return;
      }
    }

    setIsConfirming(true);

    try {
      const receipt = await api.confirmPaidSale(workspaceId, {
        requestId: confirmRequestIdRef.current,
        items: cart.map((line) => ({
          productId: line.productId,
          quantity: line.quantity,
          expectedUnitPrice: line.unitPrice,
        })),
        customerId: checkoutMode === 'credit' && selectedCustomerId ? selectedCustomerId : null,
        amountReceived: checkoutMode === 'credit' ? effectiveReceived : null,
        dueDate: checkoutMode === 'credit' && dueDateInput ? dueDateInput : null,
      });

      setActiveReceipt(receipt);
      setShowBuilder(false);
      setCart([]);
      setCheckoutMode('paid');
      setSelectedCustomerId('');
      setAmountReceivedInput('0');
      setDueDateInput('');
      resetAttemptId();
      setLiveStatus(
        receipt.balanceDue > 0
          ? `Credit sale ${receipt.saleReference} recorded for ${receipt.customerName}: ${formatInr(receipt.totalAmount)} total, ${formatInr(receipt.balanceDue)} balance due.`
          : `Paid sale ${receipt.saleReference} recorded for ${formatInr(receipt.totalAmount)}.`,
      );
      onSaleCompleted();
      await loadRecentSales();
    } catch (err) {
      if (err instanceof ApiClientError) {
        if (err.status === 401) {
          onSessionExpired();
          return;
        }
        if (err.code === 'PRICE_CHANGED') {
          const details = err.details as PriceChangedDetails | null;
          if (details?.revisedItems?.length) {
            const priceMap = new Map(details.revisedItems.map((item) => [item.productId, item]));
            setCart((prev) =>
              prev.map((line) => {
                const revised = priceMap.get(line.productId);
                return revised
                  ? {
                      ...line,
                      name: revised.productName,
                      sku: revised.sku,
                      unitPrice: revised.currentUnitPrice,
                    }
                  : line;
              }),
            );
            setPriceNotice(
              `Product price changed since review. Revised grand total is ${formatInr(
                details.revisedTotal,
              )} — please confirm again.`,
            );
            resetAttemptId();
            loadCatalog(searchQuery);
            return;
          }
        }
        if (err.code === 'INSUFFICIENT_STOCK') {
          const details = err.details as InsufficientStockDetails | null;
          if (details?.insufficientItems?.length) {
            const byId: Record<string, InsufficientStockItem> = {};
            for (const item of details.insufficientItems) {
              byId[item.productId] = item;
            }
            setInsufficientByProduct(byId);
          }
          setSaleError(err.message);
          loadCatalog(searchQuery);
          return;
        }
        setSaleError(err.message);
      } else {
        setSaleError('Unable to reach the BizPilot server.');
      }
    } finally {
      setIsConfirming(false);
    }
  }

  return (
    <section className="sales-panel" aria-labelledby="sales-heading">
      <div className="inventory-header">
        <div>
          <h2 id="sales-heading" className="inventory-heading">
            Sales
          </h2>
          <p className="inventory-sub">
            Record walk-in paid sales or customer credit sales, and reopen itemized receipts.
          </p>
        </div>

        <button
          type="button"
          className="pill-cta inv-add-btn"
          onClick={handleOpenNewSale}
          disabled={readOnlyDemo}
          title={readOnlyDemo ? 'Demo mode is read-only' : undefined}
        >
          New sale
        </button>
      </div>

      {showBuilder && (
        <div className="sales-builder-grid">
          {/* Left: Product search & add */}
          <div className="sales-picker-card">
            <h3 className="sales-sub-heading">Add items to cart</h3>

            <search className="sales-search-wrap">
              <label htmlFor={searchInputId} className="visually-hidden">
                Search products by name or SKU
              </label>
              <input
                ref={searchInputRef}
                id={searchInputId}
                type="search"
                className="inv-search-input"
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
                placeholder="Search products by name or SKU"
              />
            </search>

            {catalogLoading ? (
              <p className="inventory-empty-copy">Loading products…</p>
            ) : catalog.length === 0 ? (
              <p className="inventory-empty-copy">
                No matching products in this workspace. Add products in Inventory first.
              </p>
            ) : (
              <ul className="sales-picker-list">
                {catalog.map((product) => (
                  <li key={product.id} className="sales-picker-row">
                    <div className="sales-picker-info">
                      <span className="sales-picker-name">{product.name}</span>
                      <span className="sales-picker-meta tabular">
                        {product.sku} &middot; {formatInr(product.sellingPrice)} &middot;{' '}
                        {product.stockOnHand} on hand
                      </span>
                    </div>
                    <button
                      type="button"
                      className="inv-action-btn inv-action-btn--primary"
                      onClick={() => handleAddToCart(product)}
                    >
                      Add
                    </button>
                  </li>
                ))}
              </ul>
            )}
          </div>

          {/* Right: Cart Review & Checkout Mode */}
          <div className="sales-cart-card">
            <div className="sales-cart-header">
              <h3 className="sales-sub-heading">Cart review</h3>
              <span className="sales-paid-tag">
                {checkoutMode === 'paid' ? 'Walk-in paid' : 'Credit / partial'}
              </span>
            </div>

            {priceNotice && (
              <div className="form-alert form-alert--info" role="status">
                <p>{priceNotice}</p>
              </div>
            )}

            {saleError && (
              <div className="form-alert form-alert--error" role="alert">
                <p>{saleError}</p>
              </div>
            )}

            {cart.length === 0 ? (
              <p className="inventory-empty-copy">
                Add products from the catalog to build a counter sale cart.
              </p>
            ) : (
              <>
                <ul className="sales-cart-list">
                  {cart.map((line) => {
                    const lineTotal = round2(line.unitPrice * line.quantity);
                    const issue = insufficientByProduct[line.productId];
                    return (
                      <li
                        key={line.productId}
                        className={`sales-cart-line ${issue ? 'sales-cart-line--issue' : ''}`}
                      >
                        <div className="sales-cart-line-top">
                          <div>
                            <p className="sales-cart-name">{line.name}</p>
                            <p className="sales-cart-sku tabular">
                              {line.sku} &middot; {formatInr(line.unitPrice)} each
                            </p>
                          </div>
                          <p className="sales-cart-total tabular">{formatInr(lineTotal)}</p>
                        </div>

                        {issue && (
                          <p className="sales-line-warning" role="alert">
                            Needs attention: requested {issue.requestedQuantity}, only{' '}
                            {issue.availableStock} left on hand.
                          </p>
                        )}

                        <div className="sales-qty-controls">
                          <div className="sales-stepper">
                            <button
                              type="button"
                              className="stepper-btn"
                              aria-label={`Decrease quantity of ${line.name}`}
                              onClick={() => handleSetQuantity(line.productId, line.quantity - 1)}
                            >
                              &minus;
                            </button>
                            <input
                              type="number"
                              min={1}
                              step={1}
                              aria-label={`Quantity for ${line.name}`}
                              className="stepper-input tabular"
                              value={line.quantity}
                              onChange={(e) => {
                                const val = Number(e.target.value);
                                if (Number.isInteger(val) && val >= 1) {
                                  handleSetQuantity(line.productId, val);
                                }
                              }}
                            />
                            <button
                              type="button"
                              className="stepper-btn"
                              aria-label={`Increase quantity of ${line.name}`}
                              onClick={() => handleSetQuantity(line.productId, line.quantity + 1)}
                            >
                              +
                            </button>
                          </div>

                          <button
                            type="button"
                            className="sales-remove-btn"
                            onClick={() => handleRemoveLine(line.productId)}
                          >
                            Remove
                          </button>
                        </div>
                      </li>
                    );
                  })}
                </ul>

                <div className="checkout-mode-group" role="group" aria-label="Payment option">
                  <button
                    type="button"
                    aria-pressed={checkoutMode === 'paid'}
                    className={`checkout-mode-btn ${
                      checkoutMode === 'paid' ? 'checkout-mode-btn--active' : ''
                    }`}
                    onClick={() => handleCheckoutModeChange('paid')}
                  >
                    Paid in full (walk-in)
                  </button>
                  <button
                    type="button"
                    aria-pressed={checkoutMode === 'credit'}
                    className={`checkout-mode-btn ${
                      checkoutMode === 'credit' ? 'checkout-mode-btn--active' : ''
                    }`}
                    onClick={() => handleCheckoutModeChange('credit')}
                  >
                    Credit / partial payment
                  </button>
                </div>

                {checkoutMode === 'credit' && (
                  <div className="credit-fields-box">
                    <div className="form-field">
                      <div className="credit-field-label-row">
                        <label htmlFor={customerSelectId}>Customer</label>
                        {onNavigateToCustomers && (
                          <button
                            type="button"
                            className="receipt-inline-btn"
                            onClick={() => onNavigateToCustomers(null)}
                          >
                            Manage customers
                          </button>
                        )}
                      </div>
                      <select
                        id={customerSelectId}
                        className="credit-select-input"
                        value={selectedCustomerId}
                        onChange={(e) => {
                          setSelectedCustomerId(e.target.value);
                          setSaleError('');
                          resetAttemptId();
                        }}
                        disabled={customersLoading}
                      >
                        <option value="">
                          {customersLoading
                            ? 'Loading customers…'
                            : customers.length === 0
                              ? 'No customers yet — add in Customers tab'
                              : 'Select a customer'}
                        </option>
                        {customers.map((c) => (
                          <option key={c.id} value={c.id}>
                            {c.name}
                            {c.phone ? ` — ${c.phone}` : ''}
                          </option>
                        ))}
                      </select>
                    </div>

                    <div className="credit-inputs-row">
                      <div className="form-field">
                        <label htmlFor={amountReceivedId}>Amount received now (₹)</label>
                        <input
                          id={amountReceivedId}
                          type="number"
                          min="0"
                          max={grandTotal}
                          step="0.01"
                          value={amountReceivedInput}
                          onChange={(e) => {
                            setAmountReceivedInput(e.target.value);
                            setSaleError('');
                            resetAttemptId();
                          }}
                        />
                      </div>

                      <div className="form-field">
                        <label htmlFor={dueDateId}>Due date (optional)</label>
                        <input
                          id={dueDateId}
                          type="date"
                          value={dueDateInput}
                          onChange={(e) => {
                            setDueDateInput(e.target.value);
                            resetAttemptId();
                          }}
                        />
                        <div className="due-date-shortcuts">
                          <button
                            type="button"
                            className="due-shortcut-btn"
                            onClick={() => {
                              setDueDateInput(getKolkataDateOffset(1));
                              resetAttemptId();
                            }}
                          >
                            Tomorrow
                          </button>
                          {dueDateInput && (
                            <button
                              type="button"
                              className="due-shortcut-btn"
                              onClick={() => {
                                setDueDateInput('');
                                resetAttemptId();
                              }}
                            >
                              Clear
                            </button>
                          )}
                        </div>
                      </div>
                    </div>
                  </div>
                )}

                <div className="sales-totals-box">
                  {checkoutMode === 'credit' && (
                    <div className="sales-total-row">
                      <span>Customer</span>
                      <strong className={!selectedCustomer && remainingBalance > 0 ? 'adjust-stat-value--error' : ''}>
                        {selectedCustomer
                          ? `${selectedCustomer.name}${selectedCustomer.phone ? ` (${selectedCustomer.phone})` : ''}`
                          : remainingBalance > 0
                            ? 'Required'
                            : 'Walk-in'}
                      </strong>
                    </div>
                  )}
                  <div className="sales-total-row">
                    <span>Grand total</span>
                    <strong className="sales-grand-total tabular">{formatInr(grandTotal)}</strong>
                  </div>
                  <div className="sales-total-row sales-total-row--muted">
                    <span>
                      {checkoutMode === 'paid' ? 'Payment received at counter' : 'Amount received now'}
                    </span>
                    <span className="tabular">{formatInr(effectiveReceived)}</span>
                  </div>
                  {checkoutMode === 'credit' && (
                    <div className="sales-total-row">
                      <span>Remaining balance</span>
                      <strong className="tabular">
                        {formatInr(remainingBalance)}
                        {dueDateInput ? ` · Due ${formatDateYmd(dueDateInput)}` : ''}
                      </strong>
                    </div>
                  )}
                </div>

                <div className="sales-confirm-actions">
                  <button
                    type="button"
                    className="pill-cta pill-cta--outline"
                    onClick={() => setShowBuilder(false)}
                    disabled={isConfirming}
                  >
                    Cancel
                  </button>
                  <button
                    type="button"
                    className="pill-cta sales-confirm-btn"
                    onClick={handleConfirmSale}
                    disabled={
                      isConfirming ||
                      (checkoutMode === 'credit' &&
                        (!creditAmountValid || (remainingBalance > 0 && !selectedCustomerId)))
                    }
                  >
                    {isConfirming
                      ? 'Recording sale…'
                      : checkoutMode === 'credit' && remainingBalance > 0
                        ? 'Confirm credit sale'
                        : 'Confirm paid sale'}
                  </button>
                </div>
              </>
            )}
          </div>
        </div>
      )}

      {activeReceipt && (
        <article className="receipt-panel" aria-labelledby="receipt-heading">
          <div className="receipt-panel-top">
            <div>
              <p className="receipt-shop-label">{businessName}</p>
              <h3 id="receipt-heading" className="receipt-panel-ref tabular">
                Receipt {activeReceipt.saleReference}
              </h3>
              <p className="receipt-panel-time">{formatTimestamp(activeReceipt.createdAt)}</p>
              {activeReceipt.customerName && (
                <p className="receipt-customer-line">
                  Customer: <strong>{activeReceipt.customerName}</strong>
                  {activeReceipt.customerPhone ? ` (${activeReceipt.customerPhone})` : ''}
                </p>
              )}
              {activeReceipt.dueDate && (
                <p className="receipt-panel-time tabular">
                  Due date: {formatDateYmd(activeReceipt.dueDate)}
                </p>
              )}
            </div>
            {activeReceipt.balanceDue === 0 ? (
              <span className="inv-status-pill inv-status--ok">
                <span aria-hidden="true">✓</span>
                <span>Paid</span>
              </span>
            ) : activeReceipt.overdue ? (
              <span className="inv-status-pill inv-status--out">Overdue</span>
            ) : (
              <span className="inv-status-pill inv-status--low">Balance due</span>
            )}
          </div>

          <ul className="receipt-lines-list">
            {activeReceipt.lines.map((line) => (
              <li key={line.id} className="receipt-line-row">
                <div>
                  <p className="receipt-line-name">{line.productName}</p>
                  <p className="receipt-line-meta tabular">
                    {line.sku} &middot; {line.quantity} &times; {formatInr(line.unitPrice)}
                  </p>
                </div>
                <strong className="receipt-line-total tabular">{formatInr(line.lineTotal)}</strong>
              </li>
            ))}
          </ul>

          <dl className="receipt-summary-dl">
            <div className="receipt-summary-row">
              <dt>Grand total</dt>
              <dd className="tabular">{formatInr(activeReceipt.totalAmount)}</dd>
            </div>
            <div className="receipt-summary-row">
              <dt>Received at sale</dt>
              <dd className="tabular">{formatInr(activeReceipt.initialPaidAmount)}</dd>
            </div>
            <div className="receipt-summary-row receipt-summary-row--paid">
              <dt>Total paid</dt>
              <dd className="tabular">{formatInr(activeReceipt.amountPaid)}</dd>
            </div>
            <div className="receipt-summary-row">
              <dt>Current balance</dt>
              <dd
                className={`tabular ${
                  activeReceipt.balanceDue > 0 ? 'adjust-stat-value--error' : ''
                }`}
              >
                {formatInr(activeReceipt.balanceDue)}
              </dd>
            </div>
          </dl>

          {activeReceipt.laterPayments.length > 0 && (
            <div className="receipt-later-payments">
              <h4 className="inventory-history-title">Later payments</h4>
              <ol className="inventory-history-list">
                {activeReceipt.laterPayments.map((payment) => (
                  <li key={payment.id} className="inventory-history-item">
                    <span className="history-delta history-delta--up tabular">
                      +{formatInr(payment.amount)}
                    </span>
                    <span className="history-reason">Payment received</span>
                    <span className="history-balance tabular">
                      {formatTimestamp(payment.paidAt)}
                    </span>
                  </li>
                ))}
              </ol>
            </div>
          )}

          <div className="receipt-panel-actions">
            <button
              type="button"
              className="pill-cta pill-cta--outline"
              onClick={() => setActiveReceipt(null)}
            >
              Close receipt
            </button>
            {activeReceipt.balanceDue > 0 &&
              activeReceipt.customerId &&
              onNavigateToCustomers && (
                <button
                  type="button"
                  className="pill-cta pill-cta--outline"
                  onClick={() => onNavigateToCustomers(activeReceipt.customerId)}
                >
                  Collect in Customers
                </button>
              )}
            <button
              type="button"
              className="pill-cta"
              onClick={handleOpenNewSale}
              disabled={readOnlyDemo}
              title={readOnlyDemo ? 'Demo mode is read-only' : undefined}
            >
              New sale
            </button>
          </div>
        </article>
      )}

      <div className="recent-sales-block">
        <h3 className="sales-sub-heading">Recent sales</h3>

        {recentLoading ? (
          <p className="inventory-empty-copy">Loading recent sales…</p>
        ) : recentSales.length === 0 ? (
          <p className="inventory-empty-copy">
            No sales recorded yet. Click New sale to ring up items at the counter.
          </p>
        ) : (
          <ul className="recent-sales-list">
            {recentSales.map((sale) => (
              <li key={sale.id} className="recent-sale-row">
                <div className="recent-sale-info">
                  <div className="inventory-title-row">
                    <span className="recent-sale-ref tabular">{sale.saleReference}</span>
                    {sale.customerName && (
                      <span className="sales-paid-tag">{sale.customerName}</span>
                    )}
                    {sale.balanceDue === 0 ? (
                      <span className="inv-status-pill inv-status--ok">Paid</span>
                    ) : sale.overdue ? (
                      <span className="inv-status-pill inv-status--out tabular">
                        Overdue {formatInr(sale.balanceDue)}
                      </span>
                    ) : (
                      <span className="inv-status-pill inv-status--low tabular">
                        Due {formatInr(sale.balanceDue)}
                      </span>
                    )}
                  </div>
                  <span className="recent-sale-meta tabular">
                    {formatTimestamp(sale.createdAt)} &middot; {sale.totalUnits}{' '}
                    {sale.totalUnits === 1 ? 'unit' : 'units'}
                  </span>
                </div>
                <div className="recent-sale-right">
                  <strong className="recent-sale-total tabular">
                    {formatInr(sale.totalAmount)}
                  </strong>
                  <button
                    type="button"
                    className="inv-action-btn"
                    onClick={() => handleOpenReceipt(sale.id)}
                    disabled={receiptLoadingId !== null}
                  >
                    {receiptLoadingId === sale.id ? 'Opening…' : 'View receipt'}
                  </button>
                </div>
              </li>
            ))}
          </ul>
        )}
      </div>

      <p className="visually-hidden" role="status" aria-live="polite" aria-atomic="true">
        {liveStatus}
      </p>
    </section>
  );
}
