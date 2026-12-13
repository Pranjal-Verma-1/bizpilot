import { DEMO_CONFIG, deriveSaleMetrics, formatRupees } from '../data/demoSale';

export function ShopQuestions() {
  const metrics = deriveSaleMetrics(DEMO_CONFIG);
  const scaleMax = DEMO_CONFIG.initialStock;
  const remainingPct = (metrics.remainingStock / scaleMax) * 100;
  const thresholdPct = (DEMO_CONFIG.lowStockThreshold / scaleMax) * 100;
  const belowCountLabel =
    metrics.belowThresholdBy === 1 ? 'one unit' : `${metrics.belowThresholdBy} units`;

  return (
    <section
      id="shop-questions"
      className="questions-section"
      aria-labelledby="shop-questions-heading"
    >
      <div className="container">
        <div className="questions-outer-panel">
          <header className="questions-header">
            <h2 id="shop-questions-heading" tabIndex={-1} className="questions-heading">
              Three questions <span className="questions-heading-accent">about your shop.</span>
            </h2>
            <p className="questions-context">
              A look at the completed example sale at {DEMO_CONFIG.shopName}.
            </p>
          </header>

          <div className="questions-grid">
            {/* Card 1: What sold? */}
            <article className="question-card question-card--rose">
              <div className="question-card-grain" aria-hidden="true" />
              <div className="question-visual">
                <div
                  className="slip-card slip-card--cream"
                  role="group"
                  aria-label={`Receipt slip: ${DEMO_CONFIG.saleQuantity} ${DEMO_CONFIG.productName} at ${formatRupees(DEMO_CONFIG.unitPrice)}, total ${formatRupees(metrics.saleTotal)}`}
                >
                  <div className="slip-cream-top">
                    <span className="slip-product">{DEMO_CONFIG.productName}</span>
                    <span className="slip-qty-price tabular">
                      {DEMO_CONFIG.saleQuantity} &times; {formatRupees(DEMO_CONFIG.unitPrice)}
                    </span>
                  </div>
                  <div className="slip-cream-total-row">
                    <span className="slip-total-label">Sale total</span>
                    <span className="slip-total-hero tabular">
                      {formatRupees(metrics.saleTotal)}
                    </span>
                  </div>
                </div>
              </div>

              <h3 className="question-card-title">What sold?</h3>
              <p className="question-card-caption">
                {DEMO_CONFIG.saleQuantity} {DEMO_CONFIG.productName} at{' '}
                {formatRupees(DEMO_CONFIG.unitPrice)} each, recorded as a{' '}
                {formatRupees(metrics.saleTotal)} sale.
              </p>
            </article>

            {/* Card 2: What needs restocking? */}
            <article className="question-card question-card--dark">
              <div className="question-visual">
                <div
                  className="gauge-card"
                  role="group"
                  aria-label={`Stock gauge from 0 to ${scaleMax}: ${metrics.remainingStock} remaining, review threshold ${DEMO_CONFIG.lowStockThreshold}`}
                >
                  {/* Top track labels: Threshold 10 */}
                  <div className="gauge-top-row">
                    <div
                      className="gauge-marker gauge-marker--threshold"
                      style={{ left: `${thresholdPct}%` }}
                    >
                      <span className="gauge-label-threshold tabular">
                        Threshold <strong className="gauge-num-threshold">{DEMO_CONFIG.lowStockThreshold}</strong>
                      </span>
                      <span className="gauge-tick gauge-tick--down" aria-hidden="true" />
                    </div>
                  </div>

                  {/* Track */}
                  <div className="gauge-track-wrap">
                    <div className="gauge-track">
                      <div
                        className="gauge-fill"
                        style={{ width: `${remainingPct}%` }}
                      />
                      <div
                        className="gauge-threshold-line"
                        style={{ left: `${thresholdPct}%` }}
                        aria-hidden="true"
                      />
                    </div>
                  </div>

                  {/* Bottom track labels: 0, 9 remaining, 12 */}
                  <div className="gauge-bottom-row">
                    <span className="gauge-bound gauge-bound--min tabular">0</span>
                    <div
                      className="gauge-marker gauge-marker--stock"
                      style={{ left: `${remainingPct}%` }}
                    >
                      <span className="gauge-tick gauge-tick--up" aria-hidden="true" />
                      <span className="gauge-label-stock tabular">
                        <strong className="gauge-num-stock">{metrics.remainingStock}</strong> left
                      </span>
                    </div>
                    <span className="gauge-bound gauge-bound--max tabular">{scaleMax}</span>
                  </div>
                </div>
              </div>

              <h3 className="question-card-title">What needs restocking?</h3>
              <p className="question-card-caption">
                {DEMO_CONFIG.productName} are {belowCountLabel} below the review threshold.
              </p>
            </article>

            {/* Card 3: How much is still due? */}
            <article className="question-card question-card--violet">
              <div className="question-card-grain" aria-hidden="true" />
              <div className="question-visual">
                <div
                  className="slip-card slip-card--white"
                  role="group"
                  aria-label={`Payment slip: Sale total ${formatRupees(metrics.saleTotal)}, Received ${formatRupees(DEMO_CONFIG.amountReceived)}, Outstanding ${formatRupees(metrics.outstandingAmount)}`}
                >
                  <dl className="payment-slip-dl">
                    <div className="payment-slip-row">
                      <dt>Sale total</dt>
                      <dd className="tabular">{formatRupees(metrics.saleTotal)}</dd>
                    </div>
                    <div className="payment-slip-row">
                      <dt>Received</dt>
                      <dd className="tabular">{formatRupees(DEMO_CONFIG.amountReceived)}</dd>
                    </div>
                    <div className="payment-slip-row payment-slip-row--outstanding">
                      <dt>Outstanding</dt>
                      <dd className="tabular">{formatRupees(metrics.outstandingAmount)}</dd>
                    </div>
                  </dl>
                </div>
              </div>

              <h3 className="question-card-title">How much is still due?</h3>
              <p className="question-card-caption">
                {formatRupees(metrics.outstandingAmount)} remains outstanding from the{' '}
                {formatRupees(metrics.saleTotal)} sale after{' '}
                {formatRupees(DEMO_CONFIG.amountReceived)} was received.
              </p>
            </article>
          </div>
        </div>
      </div>
    </section>
  );
}
