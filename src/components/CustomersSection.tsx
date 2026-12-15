import { useCallback, useEffect, useId, useRef, useState, type FormEvent } from 'react';
import {
  api,
  ApiClientError,
  type CustomerDetailResponse,
  type CustomerReceiptSummary,
  type CustomerSummaryItem,
  type SaleReceiptResponse,
} from '../api/client';

interface CustomersSectionProps {
  workspaceId: string;
  readOnlyDemo?: boolean;
  initialCustomerId?: string | null;
  onCustomerOpened?: () => void;
  onOpenReceipt: (saleId: string) => void;
  onPaymentRecorded?: () => void;
  onSessionExpired: () => void;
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

function round2(n: number): number {
  return Math.round(n * 100) / 100;
}

function newRequestId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `req-${Date.now()}-${Math.random().toString(16).slice(2)}`;
}

export function CustomersSection({
  workspaceId,
  readOnlyDemo = false,
  initialCustomerId,
  onCustomerOpened,
  onOpenReceipt,
  onPaymentRecorded,
  onSessionExpired,
}: CustomersSectionProps) {
  const [customers, setCustomers] = useState<CustomerSummaryItem[]>([]);
  const [searchQuery, setSearchQuery] = useState('');
  const [loadingList, setLoadingList] = useState(true);
  const [listError, setListError] = useState('');

  const [selectedCustomerId, setSelectedCustomerId] = useState<string | null>(null);
  const [customerDetail, setCustomerDetail] = useState<CustomerDetailResponse | null>(null);
  const [detailLoading, setDetailLoading] = useState(false);
  const [detailError, setDetailError] = useState('');

  // Create / Edit modal state
  const [modalMode, setModalMode] = useState<'add' | 'edit' | null>(null);
  const [editingCustomer, setEditingCustomer] = useState<CustomerSummaryItem | null>(null);
  const [formName, setFormName] = useState('');
  const [formPhone, setFormPhone] = useState('');
  const [modalError, setModalError] = useState('');
  const [isSavingCustomer, setIsSavingCustomer] = useState(false);

  // Payment preview & confirmation state against an open receipt
  const [paymentTarget, setPaymentTarget] = useState<CustomerReceiptSummary | null>(null);
  const [paymentAmountInput, setPaymentAmountInput] = useState('');
  const [paymentError, setPaymentError] = useState('');
  const [paymentSuccessReceipt, setPaymentSuccessReceipt] = useState<SaleReceiptResponse | null>(
    null,
  );
  const [isRecordingPayment, setIsRecordingPayment] = useState(false);
  const [liveStatus, setLiveStatus] = useState('');

  const paymentRequestIdRef = useRef<string>(newRequestId());
  const dialogRef = useRef<HTMLDialogElement>(null);
  const nameInputRef = useRef<HTMLInputElement>(null);
  const searchInputId = useId();
  const nameId = useId();
  const phoneId = useId();
  const payAmountId = useId();

  const loadCustomers = useCallback(
    async (query: string) => {
      setLoadingList(true);
      setListError('');
      try {
        const list = await api.listCustomers(workspaceId, query);
        setCustomers(list);
      } catch (err) {
        if (err instanceof ApiClientError) {
          if (err.status === 401) {
            onSessionExpired();
            return;
          }
          setListError(err.message);
        } else {
          setListError('Unable to load customers right now.');
        }
      } finally {
        setLoadingList(false);
      }
    },
    [workspaceId, onSessionExpired],
  );

  const loadCustomerDetail = useCallback(
    async (customerId: string) => {
      setDetailLoading(true);
      setDetailError('');
      try {
        const detail = await api.getCustomerDetail(workspaceId, customerId);
        setCustomerDetail(detail);
      } catch (err) {
        if (err instanceof ApiClientError) {
          if (err.status === 401) {
            onSessionExpired();
            return;
          }
          setDetailError(err.message);
        } else {
          setDetailError('Unable to load customer ledger.');
        }
      } finally {
        setDetailLoading(false);
      }
    },
    [workspaceId, onSessionExpired],
  );

  useEffect(() => {
    const timer = window.setTimeout(() => {
      loadCustomers(searchQuery);
    }, 100);
    return () => window.clearTimeout(timer);
  }, [searchQuery, loadCustomers]);

  useEffect(() => {
    if (!initialCustomerId) return;
    setSelectedCustomerId(initialCustomerId);
    setPaymentTarget(null);
    setPaymentAmountInput('');
    setPaymentError('');
    setPaymentSuccessReceipt(null);
    loadCustomerDetail(initialCustomerId).finally(() => {
      onCustomerOpened?.();
    });
  }, [initialCustomerId, loadCustomerDetail, onCustomerOpened]);

  useEffect(() => {
    const dialog = dialogRef.current;
    if (!dialog) return;
    if (modalMode && !dialog.open) {
      dialog.showModal();
      window.setTimeout(() => nameInputRef.current?.focus(), 0);
    } else if (!modalMode && dialog.open) {
      dialog.close();
    }
  }, [modalMode]);

  function openAddModal() {
    if (readOnlyDemo) return;
    setEditingCustomer(null);
    setFormName('');
    setFormPhone('');
    setModalError('');
    setModalMode('add');
  }

  function openEditModal(customer: CustomerSummaryItem) {
    if (readOnlyDemo) return;
    setEditingCustomer(customer);
    setFormName(customer.name);
    setFormPhone(customer.phone ?? '');
    setModalError('');
    setModalMode('edit');
  }

  function closeModal() {
    setModalMode(null);
    setEditingCustomer(null);
    setModalError('');
  }

  async function handleSaveCustomer(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (isSavingCustomer) return;

    const trimmedName = formName.trim();
    if (!trimmedName) {
      setModalError('Customer name is required.');
      return;
    }

    setIsSavingCustomer(true);
    setModalError('');
    try {
      const payload = {
        name: trimmedName,
        phone: formPhone.trim() || null,
      };
      let saved: CustomerSummaryItem;
      if (modalMode === 'edit' && editingCustomer) {
        saved = await api.updateCustomer(workspaceId, editingCustomer.id, payload);
        setLiveStatus(`Updated customer ${saved.name}.`);
      } else {
        saved = await api.createCustomer(workspaceId, payload);
        setLiveStatus(`Added customer ${saved.name}.`);
      }

      closeModal();
      await loadCustomers(searchQuery);
      if (selectedCustomerId === saved.id) {
        await loadCustomerDetail(saved.id);
      }
    } catch (err) {
      if (err instanceof ApiClientError) {
        if (err.status === 401) {
          onSessionExpired();
          return;
        }
        setModalError(err.message);
      } else {
        setModalError('Unable to save customer.');
      }
    } finally {
      setIsSavingCustomer(false);
    }
  }

  function handleSelectCustomer(customerId: string) {
    setSelectedCustomerId(customerId);
    setPaymentTarget(null);
    setPaymentAmountInput('');
    setPaymentError('');
    setPaymentSuccessReceipt(null);
    loadCustomerDetail(customerId);
  }

  function handleStartPayment(receipt: CustomerReceiptSummary) {
    if (readOnlyDemo) return;
    setPaymentTarget(receipt);
    setPaymentAmountInput(String(receipt.balanceDue));
    setPaymentError('');
    setPaymentSuccessReceipt(null);
    paymentRequestIdRef.current = newRequestId();
  }

  function handlePaymentAmountChange(raw: string) {
    setPaymentAmountInput(raw);
    setPaymentError('');
    paymentRequestIdRef.current = newRequestId();
  }

  const parsedPaymentAmount = Number(paymentAmountInput);
  const hasValidPaymentNumber =
    paymentAmountInput.trim() !== '' &&
    Number.isFinite(parsedPaymentAmount) &&
    parsedPaymentAmount > 0 &&
    Math.round(parsedPaymentAmount * 100) === Math.round(Number(parsedPaymentAmount.toFixed(2)) * 100);
  const roundedPaymentAmount = hasValidPaymentNumber ? round2(parsedPaymentAmount) : 0;
  const paymentPreviewRemaining =
    paymentTarget && hasValidPaymentNumber
      ? round2(paymentTarget.balanceDue - roundedPaymentAmount)
      : null;

  async function handleConfirmPayment(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!paymentTarget || isRecordingPayment) return;

    if (!hasValidPaymentNumber) {
      setPaymentError('Enter a valid payment amount greater than ₹0.');
      return;
    }
    if (roundedPaymentAmount > paymentTarget.balanceDue) {
      setPaymentError(
        `Payment amount cannot exceed the remaining balance of ${formatInr(paymentTarget.balanceDue)}.`,
      );
      return;
    }

    setIsRecordingPayment(true);
    setPaymentError('');
    try {
      const updatedReceipt = await api.recordReceiptPayment(workspaceId, paymentTarget.saleId, {
        requestId: paymentRequestIdRef.current,
        amount: roundedPaymentAmount,
      });
      setPaymentSuccessReceipt(updatedReceipt);
      setPaymentTarget(null);
      setPaymentAmountInput('');
      paymentRequestIdRef.current = newRequestId();
      setLiveStatus(
        `Recorded ${formatInr(roundedPaymentAmount)} against ${updatedReceipt.saleReference}. Remaining balance: ${formatInr(updatedReceipt.balanceDue)}.`,
      );
      onPaymentRecorded?.();
      await loadCustomers(searchQuery);
      if (selectedCustomerId) {
        await loadCustomerDetail(selectedCustomerId);
      }
    } catch (err) {
      if (err instanceof ApiClientError) {
        if (err.status === 401) {
          onSessionExpired();
          return;
        }
        setPaymentError(err.message);
      } else {
        setPaymentError('Unable to reach the BizPilot server.');
      }
    } finally {
      setIsRecordingPayment(false);
    }
  }

  const totalWorkspaceOutstanding = round2(
    customers.reduce((sum, c) => sum + c.totalOutstanding, 0),
  );
  const totalWorkspaceOverdue = round2(customers.reduce((sum, c) => sum + c.overdueAmount, 0));

  return (
    <section className="customers-panel" aria-labelledby="customers-heading">
      <div className="inventory-header">
        <div>
          <h2 id="customers-heading" className="inventory-heading">
            Customers
          </h2>
          <p className="inventory-sub tabular">
            {customers.length === 0
              ? 'No customers added yet.'
              : `${customers.length} ${customers.length === 1 ? 'customer' : 'customers'} · ${formatInr(totalWorkspaceOutstanding)} outstanding (${formatInr(totalWorkspaceOverdue)} overdue)`}
          </p>
        </div>

        <button
          type="button"
          className="pill-cta inv-add-btn"
          onClick={openAddModal}
          disabled={readOnlyDemo}
          title={readOnlyDemo ? 'Demo mode is read-only' : undefined}
        >
          Add customer
        </button>
      </div>

      <search className="inventory-toolbar">
        <div className="inv-search-field">
          <label htmlFor={searchInputId} className="visually-hidden">
            Search customers by name or phone
          </label>
          <input
            id={searchInputId}
            type="search"
            className="inv-search-input"
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            placeholder="Search by customer name or phone"
          />
        </div>
      </search>

      {listError && (
        <div className="form-alert form-alert--error" role="alert">
          <p>{listError}</p>
        </div>
      )}

      {loadingList ? (
        <p className="inventory-empty-copy">Loading customers…</p>
      ) : customers.length === 0 ? (
        <p className="inventory-empty-copy">
          {searchQuery.trim()
            ? 'No customers match your search.'
            : 'Add a customer to record credit sales and track balances.'}
        </p>
      ) : (
        <ul className="customers-list">
          {customers.map((customer) => {
            const isSelected = selectedCustomerId === customer.id;
            return (
              <li
                key={customer.id}
                className={`customer-card ${isSelected ? 'customer-card--selected' : ''}`}
              >
                <div className="customer-card-main">
                  <div className="customer-card-identity">
                    <div className="inventory-title-row">
                      <h3 className="inventory-product-name">{customer.name}</h3>
                      {customer.overdueAmount > 0 && (
                        <span className="inv-status-pill inv-status--out">Overdue</span>
                      )}
                      {customer.overdueAmount === 0 && customer.totalOutstanding > 0 && (
                        <span className="inv-status-pill inv-status--low">Credit open</span>
                      )}
                    </div>
                    <p className="inventory-sku-line tabular">
                      {customer.phone ? customer.phone : 'No phone'} &middot;{' '}
                      {customer.openReceiptsCount}{' '}
                      {customer.openReceiptsCount === 1 ? 'open receipt' : 'open receipts'}
                    </p>
                  </div>

                  <div className="customer-card-balances">
                    <div className="inventory-metric">
                      <span className="inventory-metric-label">Outstanding</span>
                      <strong className="inventory-metric-value tabular">
                        {formatInr(customer.totalOutstanding)}
                      </strong>
                    </div>
                    <div className="inventory-metric">
                      <span className="inventory-metric-label">Overdue</span>
                      <strong
                        className={`inventory-metric-value tabular ${
                          customer.overdueAmount > 0 ? 'adjust-stat-value--error' : ''
                        }`}
                      >
                        {formatInr(customer.overdueAmount)}
                      </strong>
                    </div>
                  </div>

                  <div className="inventory-card-actions">
                    <button
                      type="button"
                      className="inv-action-btn"
                      onClick={() => openEditModal(customer)}
                      disabled={readOnlyDemo}
                      title={readOnlyDemo ? 'Demo mode is read-only' : undefined}
                    >
                      Edit
                    </button>
                    <button
                      type="button"
                      className="inv-action-btn inv-action-btn--primary"
                      onClick={() => handleSelectCustomer(customer.id)}
                    >
                      {isSelected ? 'Viewing receipts' : 'Open receipts'}
                    </button>
                  </div>
                </div>
              </li>
            );
          })}
        </ul>
      )}

      {selectedCustomerId && (
        <section className="customer-ledger-panel" aria-labelledby="customer-ledger-heading">
          {detailLoading ? (
            <p className="inventory-empty-copy">Loading customer balance and receipts…</p>
          ) : detailError ? (
            <div className="form-alert form-alert--error" role="alert">
              <p>{detailError}</p>
            </div>
          ) : customerDetail ? (
            <>
              <div className="customer-ledger-top">
                <div>
                  <h3 id="customer-ledger-heading" className="sales-sub-heading">
                    {customerDetail.name}
                  </h3>
                  <p className="inventory-sku-line tabular">
                    {customerDetail.phone ?? 'No phone'} &middot; Business date:{' '}
                    {formatDateYmd(customerDetail.businessDate)} (IST)
                  </p>
                </div>
                <button
                  type="button"
                  className="inv-action-btn"
                  onClick={() => {
                    setSelectedCustomerId(null);
                    setCustomerDetail(null);
                    setPaymentTarget(null);
                  }}
                >
                  Close ledger
                </button>
              </div>

              <div className="customer-balance-grid">
                <div className="customer-balance-box">
                  <span className="inventory-metric-label">Total outstanding</span>
                  <strong className="customer-balance-figure tabular">
                    {formatInr(customerDetail.totalOutstanding)}
                  </strong>
                  {customerDetail.openReceipts.length > 0 ? (
                    <div className="customer-receipt-links">
                      {customerDetail.openReceipts.map((r) => (
                        <button
                          key={r.saleId}
                          type="button"
                          className="receipt-ref-link tabular"
                          onClick={() => onOpenReceipt(r.saleId)}
                        >
                          {r.saleReference} ({formatInr(r.balanceDue)})
                        </button>
                      ))}
                    </div>
                  ) : (
                    <p className="customer-balance-note">All receipts settled.</p>
                  )}
                </div>

                <div className="customer-balance-box">
                  <span className="inventory-metric-label">Overdue portion</span>
                  <strong
                    className={`customer-balance-figure tabular ${
                      customerDetail.overdueAmount > 0 ? 'adjust-stat-value--error' : ''
                    }`}
                  >
                    {formatInr(customerDetail.overdueAmount)}
                  </strong>
                  {customerDetail.openReceipts.some((r) => r.overdue) ? (
                    <div className="customer-receipt-links">
                      {customerDetail.openReceipts
                        .filter((r) => r.overdue)
                        .map((r) => (
                          <button
                            key={r.saleId}
                            type="button"
                            className="receipt-ref-link receipt-ref-link--overdue tabular"
                            onClick={() => onOpenReceipt(r.saleId)}
                          >
                            {r.saleReference} ({formatInr(r.balanceDue)})
                          </button>
                        ))}
                    </div>
                  ) : (
                    <p className="customer-balance-note">No overdue receipts.</p>
                  )}
                </div>
              </div>

              {paymentSuccessReceipt && (
                <div className="form-alert form-alert--info" role="status">
                  <p>
                    Payment recorded on {paymentSuccessReceipt.saleReference}. Remaining balance:{' '}
                    {formatInr(paymentSuccessReceipt.balanceDue)}.{' '}
                    <button
                      type="button"
                      className="receipt-inline-btn"
                      onClick={() => onOpenReceipt(paymentSuccessReceipt.id)}
                    >
                      View updated receipt
                    </button>
                  </p>
                </div>
              )}

              {paymentTarget && (
                <form className="payment-preview-card" onSubmit={handleConfirmPayment}>
                  <div className="sales-cart-header">
                    <h4 className="sales-sub-heading">
                      Record payment — {paymentTarget.saleReference}
                    </h4>
                    <button
                      type="button"
                      className="sales-remove-btn"
                      onClick={() => {
                        setPaymentTarget(null);
                        setPaymentError('');
                      }}
                    >
                      Cancel
                    </button>
                  </div>

                  {paymentError && (
                    <div className="form-alert form-alert--error" role="alert">
                      <p>{paymentError}</p>
                    </div>
                  )}

                  <div className="payment-input-row">
                    <div className="form-field">
                      <label htmlFor={payAmountId}>Payment amount (₹)</label>
                      <input
                        id={payAmountId}
                        type="number"
                        step="0.01"
                        min="0.01"
                        max={paymentTarget.balanceDue}
                        required
                        value={paymentAmountInput}
                        onChange={(e) => handlePaymentAmountChange(e.target.value)}
                      />
                    </div>
                    <button
                      type="button"
                      className="inv-action-btn"
                      onClick={() => handlePaymentAmountChange(String(paymentTarget.balanceDue))}
                    >
                      Full balance ({formatInr(paymentTarget.balanceDue)})
                    </button>
                  </div>

                  <div className="adjust-summary-grid">
                    <div className="adjust-stat">
                      <span className="adjust-stat-label">Current balance</span>
                      <strong className="adjust-stat-value tabular">
                        {formatInr(paymentTarget.balanceDue)}
                      </strong>
                    </div>
                    <div className="adjust-stat">
                      <span className="adjust-stat-label">Payment preview</span>
                      <strong className="adjust-stat-value tabular">
                        {hasValidPaymentNumber ? formatInr(roundedPaymentAmount) : '—'}
                      </strong>
                    </div>
                    <div className="adjust-stat">
                      <span className="adjust-stat-label">Balance after payment</span>
                      <strong
                        className={`adjust-stat-value tabular ${
                          paymentPreviewRemaining !== null && paymentPreviewRemaining < 0
                            ? 'adjust-stat-value--error'
                            : ''
                        }`}
                      >
                        {paymentPreviewRemaining === null
                          ? '—'
                          : paymentPreviewRemaining < 0
                            ? `${formatInr(paymentPreviewRemaining)} (exceeds balance)`
                            : formatInr(paymentPreviewRemaining)}
                      </strong>
                    </div>
                  </div>

                  <div className="sales-confirm-actions">
                    <button
                      type="submit"
                      className="pill-cta"
                      disabled={
                        isRecordingPayment ||
                        !hasValidPaymentNumber ||
                        (paymentPreviewRemaining !== null && paymentPreviewRemaining < 0)
                      }
                    >
                      {isRecordingPayment ? 'Recording payment…' : 'Confirm payment'}
                    </button>
                  </div>
                </form>
              )}

              <div className="customer-receipts-group">
                <h4 className="sales-sub-heading">Open receipts</h4>
                {customerDetail.openReceipts.length === 0 ? (
                  <p className="inventory-empty-copy">No open receipts for this customer.</p>
                ) : (
                  <ul className="recent-sales-list">
                    {customerDetail.openReceipts.map((receipt) => (
                      <li key={receipt.saleId} className="recent-sale-row">
                        <div className="recent-sale-info">
                          <div className="inventory-title-row">
                            <button
                              type="button"
                              className="receipt-ref-link tabular"
                              onClick={() => onOpenReceipt(receipt.saleId)}
                            >
                              {receipt.saleReference}
                            </button>
                            {receipt.overdue ? (
                              <span className="inv-status-pill inv-status--out">Overdue</span>
                            ) : receipt.dueDate ? (
                              <span className="inv-status-pill inv-status--low">
                                Due {formatDateYmd(receipt.dueDate)}
                              </span>
                            ) : (
                              <span className="sales-paid-tag">Undated</span>
                            )}
                          </div>
                          <span className="recent-sale-meta tabular">
                            {formatTimestamp(receipt.createdAt)} &middot; Total{' '}
                            {formatInr(receipt.totalAmount)} &middot; Paid{' '}
                            {formatInr(receipt.amountPaid)}
                          </span>
                        </div>
                        <div className="recent-sale-right">
                          <strong className="recent-sale-total tabular">
                            Due {formatInr(receipt.balanceDue)}
                          </strong>
                          <button
                            type="button"
                            className="inv-action-btn inv-action-btn--primary"
                            onClick={() => handleStartPayment(receipt)}
                            disabled={readOnlyDemo}
                            title={readOnlyDemo ? 'Demo mode is read-only' : undefined}
                          >
                            Record payment
                          </button>
                        </div>
                      </li>
                    ))}
                  </ul>
                )}
              </div>

              {customerDetail.settledReceipts.length > 0 && (
                <div className="customer-receipts-group">
                  <h4 className="sales-sub-heading">Settled receipts</h4>
                  <ul className="recent-sales-list">
                    {customerDetail.settledReceipts.map((receipt) => (
                      <li key={receipt.saleId} className="recent-sale-row">
                        <div className="recent-sale-info">
                          <div className="inventory-title-row">
                            <button
                              type="button"
                              className="receipt-ref-link tabular"
                              onClick={() => onOpenReceipt(receipt.saleId)}
                            >
                              {receipt.saleReference}
                            </button>
                            <span className="inv-status-pill inv-status--ok">Paid</span>
                          </div>
                          <span className="recent-sale-meta tabular">
                            {formatTimestamp(receipt.createdAt)} &middot; Total{' '}
                            {formatInr(receipt.totalAmount)}
                          </span>
                        </div>
                        <div className="recent-sale-right">
                          <button
                            type="button"
                            className="inv-action-btn"
                            onClick={() => onOpenReceipt(receipt.saleId)}
                          >
                            View receipt
                          </button>
                        </div>
                      </li>
                    ))}
                  </ul>
                </div>
              )}
            </>
          ) : null}
        </section>
      )}

      <dialog
        ref={dialogRef}
        className="biz-dialog"
        aria-labelledby="customer-dialog-title"
        onCancel={(e) => {
          e.preventDefault();
          closeModal();
        }}
      >
        {modalMode && (
          <form className="dialog-form" onSubmit={handleSaveCustomer}>
            <div className="dialog-header">
              <h3 id="customer-dialog-title" className="dialog-title">
                {modalMode === 'add' ? 'Add customer' : `Edit ${editingCustomer?.name ?? 'customer'}`}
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

            <div className="dialog-fields">
              <div className="form-field">
                <label htmlFor={nameId}>Customer name</label>
                <input
                  ref={nameInputRef}
                  id={nameId}
                  type="text"
                  required
                  maxLength={140}
                  value={formName}
                  onChange={(e) => setFormName(e.target.value)}
                  placeholder="e.g. Meera Shah"
                />
              </div>

              <div className="form-field">
                <label htmlFor={phoneId}>Phone number (optional)</label>
                <input
                  id={phoneId}
                  type="tel"
                  maxLength={32}
                  value={formPhone}
                  onChange={(e) => setFormPhone(e.target.value)}
                  placeholder="e.g. 9876543210"
                />
              </div>
            </div>

            <div className="dialog-actions">
              <button
                type="button"
                className="pill-cta pill-cta--outline"
                onClick={closeModal}
                disabled={isSavingCustomer}
              >
                Cancel
              </button>
              <button type="submit" className="pill-cta" disabled={isSavingCustomer}>
                {isSavingCustomer
                  ? 'Saving…'
                  : modalMode === 'add'
                    ? 'Save customer'
                    : 'Save changes'}
              </button>
            </div>
          </form>
        )}
      </dialog>

      <p className="visually-hidden" role="status" aria-live="polite" aria-atomic="true">
        {liveStatus}
      </p>
    </section>
  );
}
