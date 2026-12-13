import { DEMO_CONFIG, deriveSaleMetrics } from '../data/demoSale';

interface FaqItem {
  question: string;
  answer: string;
}

export function FaqSection() {
  const metrics = deriveSaleMetrics(DEMO_CONFIG);

  const items: readonly FaqItem[] = [
    {
      question: 'Can I try a sale with sample data?',
      answer: `Yes. Click Record demo sale in the ${DEMO_CONFIG.shopName} preview to simulate selling ${DEMO_CONFIG.saleQuantity} ${DEMO_CONFIG.productName}, then click Reset demo to restore the starting stock and replay it.`,
    },
    {
      question: 'Why are the notebooks flagged?',
      answer: `After the example sale, remaining stock drops to ${metrics.remainingStock} units, which is below the configured threshold of ${DEMO_CONFIG.lowStockThreshold}. BizPilot flags the item for review whenever remaining stock falls under that threshold.`,
    },
    {
      question: 'Does reviewing stock place an order?',
      answer:
        'No. The recommendation is strictly for owner review, and this interactive demo sends no supplier order or payment request.',
    },
  ];

  return (
    <section id="faq" className="faq-section" aria-labelledby="faq-heading">
      <div className="container faq-container">
        <div className="faq-layout">
          <header className="faq-header">
            <h2 id="faq-heading" tabIndex={-1} className="faq-heading">
              Common questions
            </h2>
            <p className="faq-subtitle">
              Quick answers about how the {DEMO_CONFIG.shopName} demo works.
            </p>
          </header>

          <div className="faq-list">
            {items.map((item) => (
              <details key={item.question} className="faq-item">
                <summary className="faq-summary">
                  <span className="faq-question">{item.question}</span>
                  <svg
                    className="faq-chevron"
                    width="18"
                    height="18"
                    viewBox="0 0 18 18"
                    fill="none"
                    aria-hidden="true"
                  >
                    <path
                      d="m4.5 6.75 4.5 4.5 4.5-4.5"
                      stroke="currentColor"
                      strokeWidth="1.7"
                      strokeLinecap="round"
                      strokeLinejoin="round"
                    />
                  </svg>
                </summary>
                <div className="faq-answer-wrap">
                  <p className="faq-answer">{item.answer}</p>
                </div>
              </details>
            ))}
          </div>
        </div>
      </div>
    </section>
  );
}
