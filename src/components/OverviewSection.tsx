import { useCallback, useEffect, useState } from 'react';
import {
  api,
  ApiClientError,
  type WorkspaceOverviewResponse,
} from '../api/client';

interface OverviewSectionProps {
  workspaceId: string;
  refreshVersion: number;
  onOpenInventory: (options?: {
    openAdd?: boolean;
    focusProductId?: string;
    focusSku?: string;
    openHistory?: boolean;
  }) => void;
  onOpenSales: () => void;
  onOpenCustomers: () => void;
  onOpenReceipt: (saleId: string) => void;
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

function formatTimestampIst(iso: string): string {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return iso;
  return date.toLocaleString('en-IN', {
    dateStyle: 'medium',
    timeStyle: 'short',
    timeZone: 'Asia/Kolkata',
  });
}

export function OverviewSection({
  workspaceId,
  refreshVersion,
  onOpenInventory,
  onOpenSales,
  onOpenCustomers,
  onOpenReceipt,
  onSessionExpired,
}: OverviewSectionProps) {
  const [overview, setOverview] = useState<WorkspaceOverviewResponse | null>(null);
  const [isLoading, setIsLoading] = useState(true);
  const [errorMessage, setErrorMessage] = useState('');

  const loadOverview = useCallback(async () => {
    setIsLoading(true);
    setErrorMessage('');
    try {
      const data = await api.getWorkspaceOverview(workspaceId);
      setOverview(data);
    } catch (err) {
      if (err instanceof ApiClientError && err.status === 401) {
        onSessionExpired();
        return;
      }
      setOverview(null);
      setErrorMessage(
        err instanceof ApiClientError ? err.message : 'Unable to load workspace overview.',
      );
    } finally {
      setIsLoading(false);
    }
  }, [workspaceId, onSessionExpired]);

  useEffect(() => {
    loadOverview();
  }, [loadOverview, refreshVersion]);

  return (
    <section className="overview-panel" aria-labelledby="overview-heading">
      <div className="inventory-header">
        <div>
          <h2 id="overview-heading" className="inventory-heading">
            Overview
          </h2>
          <p className="inventory-sub tabular">
            {overview
              ? `Business date: ${formatDateYmd(overview.businessDate)} (IST)`
              : 'Shop snapshot across today’s sales, collections, balances, and stock.'}
          </p>
        </div>

        <div className="overview-quick-actions">
          <button type="button" className="inv-action-btn" onClick={onOpenSales}>
            New sale
          </button>
          <button type="button" className="inv-action-btn" onClick={() => onOpenInventory()}>
            Inventory
          </button>
          <button type="button" className="inv-action-btn" onClick={onOpenCustomers}>
            Customers
          </button>
        </div>
      </div>

      {isLoading && !overview ? (
        <div className="overview-state-box" role="status">
          <p className="inventory-empty-copy">Loading overview metrics…</p>
        </div>
      ) : errorMessage ? (
        <div className="overview-state-box overview-state-box--error" role="alert">
          <p className="overview-error-copy">{errorMessage}</p>
          <button type="button" className="pill-cta" onClick={loadOverview}>
            Retry
          </button>
        </div>
      ) : overview ? (
        <>
          <div className="overview-kpi-grid">
            <article className="overview-kpi-card">
              <div className="overview-kpi-top">
                <h3 className="overview-kpi-title">Sales today</h3>
                <span className="overview-scope-badge">Today</span>
              </div>
              <p className="overview-kpi-value tabular">{formatInr(overview.salesTodayAmount)}</p>
              <p className="overview-kpi-meta tabular">
                {overview.salesTodayCount}{' '}
                {overview.salesTodayCount === 1 ? 'receipt' : 'receipts'} recorded on{' '}
                {formatDateYmd(overview.businessDate)}
              </p>
              <button type="button" className="receipt-inline-btn" onClick={onOpenSales}>
                Go to Sales
              </button>
            </article>

            <article className="overview-kpi-card">
              <div className="overview-kpi-top">
                <h3 className="overview-kpi-title">Payments received today</h3>
                <span className="overview-scope-badge">Today</span>
              </div>
              <p className="overview-kpi-value tabular">
                {formatInr(overview.paymentsReceivedToday)}
              </p>
              <p className="overview-kpi-meta">
                Collections at sale and against older receipts today.
              </p>
              <button type="button" className="receipt-inline-btn" onClick={onOpenCustomers}>
                Collect in Customers
              </button>
            </article>

            <article className="overview-kpi-card">
              <div className="overview-kpi-top">
                <h3 className="overview-kpi-title">Outstanding now</h3>
                <span className="overview-scope-badge overview-scope-badge--current">Current</span>
              </div>
              <p className="overview-kpi-value tabular">{formatInr(overview.outstandingNow)}</p>
              <p
                className={`overview-kpi-meta tabular ${
                  overview.overdueNow > 0 ? 'adjust-stat-value--error' : ''
                }`}
              >
                Overdue now: <strong>{formatInr(overview.overdueNow)}</strong>
              </p>
              <button type="button" className="receipt-inline-btn" onClick={onOpenCustomers}>
                View customer balances
              </button>
            </article>
          </div>

          {overview.totalProducts === 0 &&
          overview.salesTodayCount === 0 &&
          overview.outstandingNow === 0 ? (
            <div className="inventory-empty-box">
              <h3 className="inventory-empty-title">Welcome to your BizPilot workspace</h3>
              <p className="inventory-empty-copy">
                Add your first product with stock and low-stock thresholds to start billing
                walk-in and credit sales.
              </p>
              <button
                type="button"
                className="pill-cta"
                onClick={() => onOpenInventory({ openAdd: true })}
              >
                Add product
              </button>
            </div>
          ) : (
            <div className="overview-actions-grid">
              <section
                className="overview-list-card"
                aria-labelledby="overview-stock-heading"
              >
                <div className="overview-list-header">
                  <div>
                    <h3 id="overview-stock-heading" className="sales-sub-heading">
                      Needs stock review
                    </h3>
                    <p className="overview-list-sub">
                      Current stock at or below threshold
                    </p>
                  </div>
                  <span className="overview-scope-badge overview-scope-badge--current">
                    Current
                  </span>
                </div>

                {overview.totalProducts === 0 ? (
                  <div className="overview-empty-inline">
                    <p className="inventory-empty-copy">No products added yet.</p>
                    <button
                      type="button"
                      className="pill-cta"
                      onClick={() => onOpenInventory({ openAdd: true })}
                    >
                      Add product
                    </button>
                  </div>
                ) : overview.needsAttentionProducts.length === 0 ? (
                  <p className="inventory-empty-copy">
                    All {overview.totalProducts}{' '}
                    {overview.totalProducts === 1 ? 'product is' : 'products are'} stocked above
                    threshold.
                  </p>
                ) : (
                  <>
                    <ul className="overview-action-list">
                      {overview.needsAttentionProducts.map((item) => (
                        <li key={item.productId} className="overview-action-row">
                          <div className="overview-action-info">
                            <div className="inventory-title-row">
                              <span className="sales-picker-name">{item.name}</span>
                              <span
                                className={`inv-status-pill ${
                                  item.status === 'OUT_OF_STOCK'
                                    ? 'inv-status--out'
                                    : 'inv-status--low'
                                }`}
                              >
                                {item.status === 'OUT_OF_STOCK' ? 'Out of stock' : 'Low stock'}
                              </span>
                            </div>
                            <span className="sales-picker-meta tabular">
                              {item.stockOnHand} {item.stockOnHand === 1 ? 'unit' : 'units'} left
                              &middot; Threshold {item.lowStockThreshold}
                            </span>
                          </div>
                          <button
                            type="button"
                            className="inv-action-btn"
                            onClick={() =>
                              onOpenInventory({
                                focusProductId: item.productId,
                                focusSku: item.sku,
                              })
                            }
                          >
                            Open in Inventory
                          </button>
                        </li>
                      ))}
                    </ul>

                    {overview.totalNeedsAttentionProducts >
                      overview.needsAttentionProducts.length && (
                      <div className="overview-truncation-row">
                        <span className="overview-truncation-copy tabular">
                          Showing {overview.needsAttentionProducts.length} of{' '}
                          {overview.totalNeedsAttentionProducts} products needing review
                        </span>
                        <button
                          type="button"
                          className="receipt-inline-btn"
                          onClick={() => onOpenInventory()}
                        >
                          View all
                        </button>
                      </div>
                    )}
                  </>
                )}
              </section>

              <section
                className="overview-list-card"
                aria-labelledby="overview-overdue-heading"
              >
                <div className="overview-list-header">
                  <div>
                    <h3 id="overview-overdue-heading" className="sales-sub-heading">
                      Overdue receipts
                    </h3>
                    <p className="overview-list-sub">
                      Current unpaid receipts past their due date
                    </p>
                  </div>
                  <span className="overview-scope-badge overview-scope-badge--current">
                    Current
                  </span>
                </div>

                {overview.overdueReceipts.length === 0 ? (
                  <p className="inventory-empty-copy">
                    No overdue receipts as of {formatDateYmd(overview.businessDate)}.
                  </p>
                ) : (
                  <>
                    <ul className="overview-action-list">
                      {overview.overdueReceipts.map((receipt) => (
                        <li key={receipt.saleId} className="overview-action-row">
                          <div className="overview-action-info">
                            <div className="inventory-title-row">
                              <span className="sales-picker-name">
                                {receipt.customerName ?? 'Customer'}
                              </span>
                              <span className="inv-status-pill inv-status--out tabular">
                                {formatInr(receipt.balanceDue)}
                              </span>
                            </div>
                            <span className="sales-picker-meta tabular">
                              {receipt.saleReference} &middot; Due {formatDateYmd(receipt.dueDate)}
                            </span>
                          </div>
                          <button
                            type="button"
                            className="inv-action-btn"
                            onClick={() => onOpenReceipt(receipt.saleId)}
                          >
                            Open receipt
                          </button>
                        </li>
                      ))}
                    </ul>

                    {overview.totalOverdueReceipts > overview.overdueReceipts.length && (
                      <div className="overview-truncation-row">
                        <span className="overview-truncation-copy tabular">
                          Showing {overview.overdueReceipts.length} of{' '}
                          {overview.totalOverdueReceipts} overdue receipts
                        </span>
                        <button
                          type="button"
                          className="receipt-inline-btn"
                          onClick={onOpenCustomers}
                        >
                          View customers
                        </button>
                      </div>
                    )}
                  </>
                )}
              </section>
            </div>
          )}

          <section
            className="overview-list-card overview-activity-card"
            aria-labelledby="overview-activity-heading"
          >
            <div className="overview-list-header">
              <div>
                <h3 id="overview-activity-heading" className="sales-sub-heading">
                  Recent activity
                </h3>
                <p className="overview-list-sub">
                  Latest 10 sales, later payments, and stock adjustments (IST)
                </p>
              </div>
              <span className="overview-scope-badge overview-scope-badge--current">
                Latest 10
              </span>
            </div>

            {overview.recentActivity.length === 0 ? (
              <p className="inventory-empty-copy">
                No recent sales, later payments, or stock adjustments yet.
              </p>
            ) : (
              <ul className="overview-action-list">
                {overview.recentActivity.map((item) => {
                  if (item.eventType === 'SALE_RECORDED') {
                    return (
                      <li
                        key={`${item.eventType}-${item.eventId}`}
                        className="overview-action-row"
                      >
                        <div className="overview-action-info">
                          <div className="inventory-title-row">
                            <span className="sales-picker-name">Sale recorded</span>
                            <span className="inv-status-pill inv-status--ok tabular">
                              {item.saleReference}
                            </span>
                          </div>
                          <span className="sales-picker-meta tabular">
                            Total: <strong>{formatInr(item.saleTotal ?? 0)}</strong> &middot;
                            Received at checkout:{' '}
                            <strong>{formatInr(item.amountReceivedAtCheckout ?? 0)}</strong>
                            {item.customerName ? ` · ${item.customerName}` : ''} &middot;{' '}
                            {formatTimestampIst(item.occurredAt)}
                          </span>
                        </div>
                        <button
                          type="button"
                          className="inv-action-btn"
                          onClick={() => item.saleId && onOpenReceipt(item.saleId)}
                        >
                          Open receipt
                        </button>
                      </li>
                    );
                  }

                  if (item.eventType === 'LATER_PAYMENT') {
                    return (
                      <li
                        key={`${item.eventType}-${item.eventId}`}
                        className="overview-action-row"
                      >
                        <div className="overview-action-info">
                          <div className="inventory-title-row">
                            <span className="sales-picker-name">Payment received later</span>
                            <span className="inv-status-pill inv-status--ok tabular">
                              {formatInr(item.paymentAmount ?? 0)}
                            </span>
                          </div>
                          <span className="sales-picker-meta tabular">
                            {item.customerName ?? 'Customer'} &middot;{' '}
                            {item.saleReference ?? 'Receipt'} &middot;{' '}
                            {formatTimestampIst(item.occurredAt)}
                          </span>
                        </div>
                        <button
                          type="button"
                          className="inv-action-btn"
                          onClick={() => item.saleId && onOpenReceipt(item.saleId)}
                        >
                          Open receipt
                        </button>
                      </li>
                    );
                  }

                  const delta = item.quantityDelta ?? 0;
                  const signedDelta = delta >= 0 ? `+${delta}` : String(delta);
                  return (
                    <li
                      key={`${item.eventType}-${item.eventId}`}
                      className="overview-action-row"
                    >
                      <div className="overview-action-info">
                        <div className="inventory-title-row">
                          <span className="sales-picker-name">Manual stock adjustment</span>
                          <span
                            className={`inv-status-pill tabular ${
                              delta >= 0 ? 'inv-status--ok' : 'inv-status--low'
                            }`}
                          >
                            {signedDelta}
                          </span>
                        </div>
                        <span className="sales-picker-meta tabular">
                          {item.productName ?? 'Product'}
                          {item.productSku ? ` (${item.productSku})` : ''} &middot; Reason:{' '}
                          {item.adjustmentReason} &middot; Balance: {item.balanceBefore} &rarr;{' '}
                          {item.balanceAfter} &middot; {formatTimestampIst(item.occurredAt)}
                        </span>
                      </div>
                      <button
                        type="button"
                        className="inv-action-btn"
                        onClick={() =>
                          item.productId &&
                          onOpenInventory({
                            focusProductId: item.productId,
                            focusSku: item.productSku ?? undefined,
                            openHistory: true,
                          })
                        }
                      >
                        Open in Inventory
                      </button>
                    </li>
                  );
                })}
              </ul>
            )}
          </section>
        </>
      ) : null}
    </section>
  );
}
