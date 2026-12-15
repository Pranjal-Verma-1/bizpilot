import type { MouseEvent } from 'react';
import { useState } from 'react';
import { DEMO_CONFIG, deriveSaleMetrics, formatRupees } from '../data/demoSale';

interface ShopDemoPanelProps {
  onOpenFullDemo?: (event: MouseEvent<HTMLAnchorElement>) => void;
}

export function ShopDemoPanel({ onOpenFullDemo }: ShopDemoPanelProps) {
  const [saleRecorded, setSaleRecorded] = useState(false);
  const [hasInteracted, setHasInteracted] = useState(false);

  const metrics = deriveSaleMetrics(DEMO_CONFIG);
  const currentStock = saleRecorded ? metrics.remainingStock : DEMO_CONFIG.initialStock;
  const isLowStock = currentStock < DEMO_CONFIG.lowStockThreshold;

  const copilotMessage = `${currentStock} notebooks left. Your low-stock threshold is ${DEMO_CONFIG.lowStockThreshold}. This sale used ${DEMO_CONFIG.saleQuantity}.`;

  const liveAnnouncement = !hasInteracted
    ? ''
    : saleRecorded
      ? `Demo sale recorded. ${copilotMessage} ${formatRupees(metrics.outstandingAmount)} outstanding.`
      : `Demo reset. ${DEMO_CONFIG.productName} stock restored to ${currentStock} units.`;

  function handleToggleSale() {
    setHasInteracted(true);
    setSaleRecorded((prev) => !prev);
  }

  return (
    <div className="preview-panel">
      <div className="preview-panel-header">
        <h2 id="demo-heading" tabIndex={-1} className="preview-title">
          Inside {DEMO_CONFIG.shopName}
        </h2>
        <span className="preview-tag">Interactive demo</span>
      </div>

      <div className="shop-record" data-recorded={saleRecorded ? 'true' : 'false'}>
        <div className="record-grid">
          <section className="record-block" aria-labelledby="record-inventory-label">
            <div className="record-block-top">
              <h3 id="record-inventory-label" className="record-section-label">
                Product &amp; Stock
              </h3>
              <span
                className={`stock-pill ${isLowStock ? 'stock-pill--low' : 'stock-pill--ok'}`}
              >
                <span className="stock-pill-icon" aria-hidden="true">
                  {isLowStock ? '!' : '✓'}
                </span>
                {isLowStock ? 'Below threshold' : 'In stock'}
              </span>
            </div>

            <div className="product-headline-row">
              <p className="product-name">{DEMO_CONFIG.productName}</p>
              <p className="product-price">{formatRupees(DEMO_CONFIG.unitPrice)} per unit</p>
            </div>

            <dl className="record-dl">
              <div className="record-dl-row">
                <dt>Stock on shelf</dt>
                <dd>
                  <span
                    key={currentStock}
                    className={`stock-count ${hasInteracted ? 'stock-count--changed' : ''}`}
                  >
                    {currentStock} units
                  </span>
                </dd>
              </div>
              <div className="record-dl-row">
                <dt>Low-stock threshold</dt>
                <dd className="tabular">{DEMO_CONFIG.lowStockThreshold} units</dd>
              </div>
            </dl>
          </section>

          <section className="record-block" aria-labelledby="record-payment-label">
            <div className="record-block-top">
              <h3 id="record-payment-label" className="record-section-label">
                Counter Sale &amp; Payment
              </h3>
              <span
                className={`payment-pill ${
                  saleRecorded ? 'payment-pill--due' : 'payment-pill--pending'
                }`}
              >
                {saleRecorded
                  ? `${formatRupees(metrics.outstandingAmount)} outstanding`
                  : 'Ready to record'}
              </span>
            </div>

            <dl className="record-dl">
              <div className="record-dl-row">
                <dt>Sale quantity</dt>
                <dd className="tabular">{DEMO_CONFIG.saleQuantity} notebooks</dd>
              </div>
              <div className="record-dl-row">
                <dt>Total</dt>
                <dd className="tabular">{formatRupees(metrics.saleTotal)} total</dd>
              </div>
              <div className="record-dl-row">
                <dt>Received</dt>
                <dd className="tabular">{formatRupees(DEMO_CONFIG.amountReceived)} received</dd>
              </div>
              {saleRecorded && (
                <div className="record-dl-row record-dl-row--highlight">
                  <dt>Balance due</dt>
                  <dd className="tabular outstanding-value">
                    {formatRupees(metrics.outstandingAmount)} outstanding
                  </dd>
                </div>
              )}
            </dl>
          </section>
        </div>

        <div className="record-footer">
          <div className="copilot-slot">
            {saleRecorded ? (
              <div className="copilot-alert">
                <span className="copilot-badge" aria-hidden="true">
                  <svg width="16" height="16" viewBox="0 0 16 16" fill="none">
                    <rect width="16" height="16" rx="4" fill="#5850FF" />
                    <path
                      d="M5 4.2h4.2L11 6v5.8a.7.7 0 0 1-.7.7H5.7a.7.7 0 0 1-.7-.7V4.2Z"
                      fill="#FFFFFF"
                    />
                  </svg>
                </span>
                <p className="copilot-text">{copilotMessage}</p>
              </div>
            ) : (
              <p className="copilot-standby">
                Record this sale to update shelf count and payment balance.
              </p>
            )}
          </div>

          <div className="record-footer-actions">
            <button
              type="button"
              className={`demo-btn ${saleRecorded ? 'demo-btn--reset' : 'demo-btn--primary'}`}
              onClick={handleToggleSale}
            >
              {saleRecorded ? 'Reset demo' : 'Record demo sale'}
            </button>
            {onOpenFullDemo && (
              <a href="/demo" className="demo-btn demo-btn--reset" onClick={onOpenFullDemo}>
                Explore full Patel Stores demo →
              </a>
            )}
          </div>
        </div>

        <p className="visually-hidden" role="status" aria-live="polite" aria-atomic="true">
          {liveAnnouncement}
        </p>
      </div>
    </div>
  );
}
