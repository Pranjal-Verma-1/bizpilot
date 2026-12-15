import { useId, useState, type FormEvent } from 'react';
import {
  api,
  ApiClientError,
  type AskAssistantResponse,
  type AssistantLanguage,
  type AssistantOperation,
} from '../api/client';
import { useRetryCooldown } from '../api/useRetryCooldown';

interface AskBizPilotCardProps {
  workspaceId: string;
  demoMode?: boolean;
  onOpenInventory: (options?: {
    openAdd?: boolean;
    focusProductId?: string;
    focusSku?: string;
  }) => void;
  onOpenSales: () => void;
  onOpenCustomers: (customerId?: string | null) => void;
  onOpenSupplier: (supplierId: string) => void;
  onOpenReceipt: (saleId: string) => void;
  onSessionExpired: () => void;
}

interface QuickQuestionPreset {
  operation: Exclude<AssistantOperation, 'UNSUPPORTED'>;
  label: string;
  language: AssistantLanguage;
}

const QUICK_QUESTIONS: QuickQuestionPreset[] = [
  {
    operation: 'TODAY_SALES_AND_COLLECTIONS',
    label: 'Aaj kitni bikri hui aur kitna paisa mila?',
    language: 'HINGLISH',
  },
  {
    operation: 'REORDER_STOCK_REVIEW',
    label: 'Kaunse products reorder ke liye review karun?',
    language: 'HINGLISH',
  },
  {
    operation: 'OVERDUE_CUSTOMERS',
    label: 'Kin customers ka paisa overdue hai?',
    language: 'HINGLISH',
  },
  {
    operation: 'OUTSTANDING_CUSTOMERS',
    label: 'Who still owes me money?',
    language: 'ENGLISH',
  },
  {
    operation: 'TOP_SELLING_PRODUCTS',
    label: 'Which products sold the most?',
    language: 'ENGLISH',
  },
];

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

function matchDemoPreset(
  rawInput: string,
): { operation: Exclude<AssistantOperation, 'UNSUPPORTED'>; language: AssistantLanguage } | null {
  const normalized = rawInput
    .trim()
    .toLowerCase()
    .replace(/[?.!,]+/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
  if (!normalized) return null;

  const exactPresets: Array<{
    phrases: string[];
    operation: Exclude<AssistantOperation, 'UNSUPPORTED'>;
    language: AssistantLanguage;
  }> = [
    {
      phrases: [
        'aaj kitni bikri hui aur kitna paisa mila',
        'aaj kitni bikri hui',
        'how much did we sell today and how much payment did we receive',
        'how much did we sell today',
        'today sales and collections',
      ],
      operation: 'TODAY_SALES_AND_COLLECTIONS',
      language: normalized.includes('aaj') || normalized.includes('bikri') ? 'HINGLISH' : 'ENGLISH',
    },
    {
      phrases: [
        'kaunse products reorder ke liye review karun',
        'which products should i review for reorder',
        'what should i reorder',
        'low stock products',
      ],
      operation: 'REORDER_STOCK_REVIEW',
      language: normalized.includes('kaunse') || normalized.includes('karun') ? 'HINGLISH' : 'ENGLISH',
    },
    {
      phrases: [
        'kin customers ka paisa overdue hai',
        'kiski payment late hai',
        'which customers have overdue payments',
        'which payments are overdue',
      ],
      operation: 'OVERDUE_CUSTOMERS',
      language:
        normalized.includes('kin') || normalized.includes('kiski') || normalized.includes('hai')
          ? 'HINGLISH'
          : 'ENGLISH',
    },
    {
      phrases: [
        'who still owes me money',
        'who has an outstanding balance',
        'kiska paisa baaki hai',
      ],
      operation: 'OUTSTANDING_CUSTOMERS',
      language: normalized.includes('kiska') || normalized.includes('baaki') ? 'HINGLISH' : 'ENGLISH',
    },
    {
      phrases: [
        'which products sold the most',
        'what sold the most this week',
        'pichhle 7 din mein kaunsa product sabse zyada bika',
      ],
      operation: 'TOP_SELLING_PRODUCTS',
      language: normalized.includes('pichhle') || normalized.includes('bika') ? 'HINGLISH' : 'ENGLISH',
    },
  ];

  for (const preset of exactPresets) {
    if (preset.phrases.includes(normalized)) {
      return { operation: preset.operation, language: preset.language };
    }
  }
  return null;
}

export function AskBizPilotCard({
  workspaceId,
  demoMode = false,
  onOpenInventory,
  onOpenSales,
  onOpenCustomers,
  onOpenSupplier,
  onOpenReceipt,
  onSessionExpired,
}: AskBizPilotCardProps) {
  const [questionInput, setQuestionInput] = useState('');
  const [isLoading, setIsLoading] = useState(false);
  const [answer, setAnswer] = useState<AskAssistantResponse | null>(null);
  const [providerError, setProviderError] = useState('');
  const [requestError, setRequestError] = useState('');
  const [lastPromptLabel, setLastPromptLabel] = useState('');
  const [usedSimulatedExample, setUsedSimulatedExample] = useState(false);
  const { cooldownSeconds, startCooldown } = useRetryCooldown();

  const inputId = useId();
  const privacyNoteId = useId();

  async function runQuickQuestion(preset: QuickQuestionPreset) {
    if (isLoading || cooldownSeconds > 0) return;
    setQuestionInput(preset.label);
    setLastPromptLabel(preset.label);
    setUsedSimulatedExample(false);
    setProviderError('');
    setRequestError('');
    setIsLoading(true);

    try {
      const res = await api.askAssistant(workspaceId, {
        operation: preset.operation,
        language: preset.language,
      });
      setAnswer(res);
    } catch (err) {
      handleError(err);
    } finally {
      setIsLoading(false);
    }
  }

  async function handleSubmitQuestion(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (isLoading || cooldownSeconds > 0) return;

    const trimmed = questionInput.trim();
    if (!trimmed) {
      setRequestError('Type a question or choose one of the quick questions below.');
      setProviderError('');
      return;
    }

    setLastPromptLabel(trimmed);
    setProviderError('');
    setRequestError('');

    if (demoMode) {
      const matched = matchDemoPreset(trimmed);
      if (!matched) {
        setAnswer(null);
        setUsedSimulatedExample(false);
        setRequestError(
          'Live Gemini free-text AI is only enabled in authenticated workspaces. In Demo mode, click any quick question or predefined example below.',
        );
        return;
      }
      setIsLoading(true);
      setUsedSimulatedExample(true);
      try {
        const res = await api.askAssistant(workspaceId, {
          operation: matched.operation,
          language: matched.language,
        });
        setAnswer(res);
      } catch (err) {
        handleError(err);
      } finally {
        setIsLoading(false);
      }
      return;
    }

    setUsedSimulatedExample(false);
    setIsLoading(true);

    try {
      const res = await api.askAssistant(workspaceId, {
        question: trimmed,
      });
      setAnswer(res);
    } catch (err) {
      handleError(err);
    } finally {
      setIsLoading(false);
    }
  }

  function handleError(err: unknown) {
    setAnswer(null);
    if (err instanceof ApiClientError) {
      if (err.status === 401) {
        onSessionExpired();
        return;
      }
      if (err.status === 429) {
        startCooldown(err.retryAfterSeconds ?? 10);
        setRequestError(err.message);
        return;
      }
      if (err.code === 'GEMINI_UNAVAILABLE') {
        setProviderError(err.message);
        return;
      }
      setRequestError(err.message);
    } else {
      setRequestError('Unable to reach the BizPilot server right now.');
    }
  }

  return (
    <section className="ask-panel" aria-labelledby="ask-bizpilot-heading">
      <div className="ask-header">
        <div>
          <h2 id="ask-bizpilot-heading" className="inventory-heading">
            Ask BizPilot
          </h2>
          <p className="inventory-sub">
            {demoMode
              ? 'Try the five deterministic quick questions on Patel Stores sample data. Live Gemini free-text AI is unlocked in authenticated workspaces.'
              : 'Ask in English or Hinglish about today’s sales, reorder review, or overdue customers.'}
          </p>
        </div>
        <span className="overview-scope-badge">
          {demoMode ? 'Simulated demo' : 'Read-only'}
        </span>
      </div>

      <form className="ask-form" onSubmit={handleSubmitQuestion}>
        <label htmlFor={inputId} className="visually-hidden">
          Ask BizPilot a question in English or Hinglish
        </label>
        <input
          id={inputId}
          type="text"
          className="inv-search-input ask-input"
          value={questionInput}
          onChange={(e) => setQuestionInput(e.target.value)}
          maxLength={400}
          aria-describedby={privacyNoteId}
          placeholder="e.g. Aaj kitni bikri hui aur kitna paisa mila? or Who is overdue?"
        />
        <button
          type="submit"
          className="pill-cta ask-submit-btn"
          disabled={isLoading || cooldownSeconds > 0}
        >
          {isLoading ? 'Checking…' : cooldownSeconds > 0 ? `Wait ${cooldownSeconds}s` : 'Ask'}
        </button>
      </form>

      <p id={privacyNoteId} className="ask-privacy-note">
        {demoMode
          ? 'Simulated Demo routing: sample questions match predefined local reports for Patel Stores and never send requests to Google Gemini. Create your own workspace for live Gemini AI.'
          : 'Free-text questions are sent to Google Gemini only to select a report. Under Gemini API free-tier terms, inputs may be reviewed or used to improve Google products—do not enter passwords, confidential data, or customer personal details. Quick questions run locally on BizPilot without Gemini.'}
      </p>

      <div className="ask-quick-block">
        <span className="ask-quick-label">Quick questions</span>
        <div className="ask-quick-list">
          {QUICK_QUESTIONS.map((preset) => (
            <button
              key={preset.operation}
              type="button"
              className="ask-quick-btn"
              disabled={isLoading || cooldownSeconds > 0}
              onClick={() => runQuickQuestion(preset)}
            >
              {preset.label}
            </button>
          ))}
        </div>
      </div>

      {isLoading && (
        <div className="overview-state-box" role="status">
          <p className="inventory-empty-copy">Checking workspace records…</p>
        </div>
      )}

      {!isLoading && providerError && (
        <div className="form-alert form-alert--info" role="alert">
          <p>
            <strong>AI free-text routing unavailable:</strong> {providerError}
          </p>
        </div>
      )}

      {!isLoading && (requestError || cooldownSeconds > 0) && (
        <div className="form-alert form-alert--error" role="alert">
          <p>
            {requestError || 'Rate limit active.'}
            {cooldownSeconds > 0 ? ` Try again in ${cooldownSeconds}s.` : ''}
          </p>
        </div>
      )}

      {!isLoading && answer && (
        <article className="ask-answer-card" aria-live="polite">
          <div className="ask-answer-top">
            <div>
              {usedSimulatedExample && (
                <p className="ask-simulated-badge">
                  Simulated demo example (predefined routing — zero Gemini calls)
                </p>
              )}
              {lastPromptLabel && <p className="ask-prompt-echo">“{lastPromptLabel}”</p>}
              <h3 className="ask-answer-headline">{answer.headline}</h3>
              <p className="ask-answer-explanation">{answer.explanation}</p>
            </div>
            <span className="overview-scope-badge overview-scope-badge--current tabular">
              {formatDateYmd(answer.businessDate)}
            </span>
          </div>

          {answer.status === 'UNSUPPORTED' && (
            <div className="ask-examples-box">
              <p className="ask-examples-title">Try one of these supported questions:</p>
              <div className="ask-quick-list">
                {QUICK_QUESTIONS.map((preset) => (
                  <button
                    key={preset.operation}
                    type="button"
                    className="ask-quick-btn"
                    disabled={isLoading || cooldownSeconds > 0}
                    onClick={() => runQuickQuestion(preset)}
                  >
                    {preset.label}
                  </button>
                ))}
              </div>
            </div>
          )}

          {answer.status === 'ANSWERED' && answer.todaySales && (
            <div className="ask-result-block">
              <div className="ask-today-grid">
                <div className="customer-balance-box">
                  <span className="inventory-metric-label">Sales today</span>
                  <strong className="customer-balance-figure tabular">
                    {formatInr(answer.todaySales.salesTodayAmount)}
                  </strong>
                  <span className="customer-balance-note tabular">
                    {answer.todaySales.salesTodayCount}{' '}
                    {answer.todaySales.salesTodayCount === 1 ? 'receipt' : 'receipts'}
                  </span>
                </div>
                <div className="customer-balance-box">
                  <span className="inventory-metric-label">Payments received today</span>
                  <strong className="customer-balance-figure tabular">
                    {formatInr(answer.todaySales.paymentsReceivedToday)}
                  </strong>
                  <span className="customer-balance-note">
                    Includes collections against earlier sales
                  </span>
                </div>
              </div>
              <div className="ask-links-row">
                <button type="button" className="inv-action-btn" onClick={onOpenSales}>
                  Open Sales
                </button>
                <button
                  type="button"
                  className="inv-action-btn"
                  onClick={() => onOpenCustomers(null)}
                >
                  Open Customers
                </button>
              </div>
            </div>
          )}

          {answer.status === 'ANSWERED' && answer.reorderReview && (
            <div className="ask-result-block">
              <div className="ask-meta-pills">
                <span className="sales-paid-tag tabular">
                  Period: {formatDateYmd(answer.reorderReview.startDate)} –{' '}
                  {formatDateYmd(answer.reorderReview.endDate)}
                </span>
                <span className="inv-status-pill inv-status--low">Advisory only</span>
                {!answer.reorderReview.anySalesInPeriod && (
                  <span className="inv-status-pill inv-status--low">
                    No sales recorded in period
                  </span>
                )}
              </div>

              {answer.reorderReview.products.length === 0 ? (
                <div className="ask-links-row">
                  <button
                    type="button"
                    className="pill-cta"
                    onClick={() =>
                      onOpenInventory({
                        openAdd: answer.reorderReview?.totalProducts === 0,
                      })
                    }
                  >
                    {answer.reorderReview.totalProducts === 0 ? 'Add product' : 'Open Inventory'}
                  </button>
                </div>
              ) : (
                <>
                  <ul className="overview-action-list">
                    {answer.reorderReview.products.map((item) => (
                      <li key={item.productId} className="overview-action-row">
                        <div className="overview-action-info">
                          <div className="inventory-title-row">
                            <span className="sales-picker-name">{item.name}</span>
                            <span className="sales-picker-meta tabular">{item.sku}</span>
                            <span
                              className={`inv-status-pill ${
                                item.status === 'OUT_OF_STOCK'
                                  ? 'inv-status--out'
                                  : item.status === 'LOW_STOCK'
                                    ? 'inv-status--low'
                                    : 'inv-status--ok'
                              }`}
                            >
                              {item.status === 'OUT_OF_STOCK'
                                ? 'Out of stock'
                                : item.status === 'LOW_STOCK'
                                  ? 'Low stock'
                                  : 'Watch velocity'}
                            </span>
                          </div>
                          <span className="sales-picker-meta tabular">
                            On hand: <strong>{item.stockOnHand}</strong> &middot; Threshold:{' '}
                            <strong>{item.lowStockThreshold}</strong> &middot; Sold (7d):{' '}
                            <strong>{item.unitsSoldLast7Days}</strong>
                          </span>
                          <span className="customer-balance-note">
                            {item.preferredSupplierId && item.preferredSupplierName ? (
                              <>
                                Preferred supplier:{' '}
                                <strong>{item.preferredSupplierName}</strong>
                              </>
                            ) : (
                              'No supplier assigned'
                            )}
                          </span>
                          <span className="customer-balance-note">{item.advisoryNote}</span>
                        </div>
                        <div className="ask-action-btns">
                          {item.preferredSupplierId && (
                            <button
                              type="button"
                              className="inv-action-btn"
                              onClick={() => onOpenSupplier(item.preferredSupplierId!)}
                            >
                              Open supplier
                            </button>
                          )}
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
                        </div>
                      </li>
                    ))}
                  </ul>
                  {answer.reorderReview.totalFlaggedProducts >
                    answer.reorderReview.displayedCount && (
                    <div className="overview-truncation-row">
                      <span className="overview-truncation-copy tabular">
                        Showing {answer.reorderReview.displayedCount} of{' '}
                        {answer.reorderReview.totalFlaggedProducts} products
                      </span>
                      <button
                        type="button"
                        className="receipt-inline-btn"
                        onClick={() => onOpenInventory()}
                      >
                        View all in Inventory
                      </button>
                    </div>
                  )}
                </>
              )}
            </div>
          )}

          {answer.status === 'ANSWERED' && answer.overdueCustomers && (
            <div className="ask-result-block">
              {answer.overdueCustomers.customers.length === 0 ? (
                <div className="ask-links-row">
                  <button
                    type="button"
                    className="inv-action-btn"
                    onClick={() => onOpenCustomers(null)}
                  >
                    Open Customers
                  </button>
                </div>
              ) : (
                <>
                  <ul className="ask-overdue-groups">
                    {answer.overdueCustomers.customers.map((group) => (
                      <li key={group.customerId} className="ask-customer-group">
                        <div className="ask-customer-group-top">
                          <div>
                            <button
                              type="button"
                              className="receipt-inline-btn ask-customer-name-btn"
                              onClick={() => onOpenCustomers(group.customerId)}
                            >
                              {group.customerName}
                            </button>
                            {group.customerPhone && (
                              <span className="sales-picker-meta tabular">
                                {' '}
                                &middot; {group.customerPhone}
                              </span>
                            )}
                          </div>
                          <span className="inv-status-pill inv-status--out tabular">
                            Customer overdue total: {formatInr(group.overdueTotal)}
                          </span>
                        </div>

                        <ul className="ask-customer-receipts">
                          {group.receipts.map((receipt) => (
                            <li key={receipt.saleId} className="ask-receipt-chip-row">
                              <span className="sales-picker-meta tabular">
                                <strong>{receipt.saleReference}</strong> &middot; Balance{' '}
                                <strong>{formatInr(receipt.balanceDue)}</strong> &middot; Due{' '}
                                {formatDateYmd(receipt.dueDate)}
                              </span>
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

                        {group.totalReceiptsForCustomer > group.displayedReceiptsForCustomer && (
                          <p className="overview-truncation-copy tabular">
                            Showing {group.displayedReceiptsForCustomer} of{' '}
                            {group.totalReceiptsForCustomer} overdue receipts for{' '}
                            {group.customerName}
                          </p>
                        )}
                      </li>
                    ))}
                  </ul>

                  {(answer.overdueCustomers.totalOverdueCustomers >
                    answer.overdueCustomers.displayedOverdueCustomers ||
                    answer.overdueCustomers.totalOverdueReceipts >
                      answer.overdueCustomers.displayedOverdueReceipts) && (
                    <div className="overview-truncation-row">
                      <span className="overview-truncation-copy tabular">
                        Showing {answer.overdueCustomers.displayedOverdueCustomers} of{' '}
                        {answer.overdueCustomers.totalOverdueCustomers} overdue customers (
                        {answer.overdueCustomers.displayedOverdueReceipts} of{' '}
                        {answer.overdueCustomers.totalOverdueReceipts} receipts)
                      </span>
                      <button
                        type="button"
                        className="receipt-inline-btn"
                        onClick={() => onOpenCustomers(null)}
                      >
                        Open Customers
                      </button>
                    </div>
                  )}
                </>
              )}
            </div>
          )}

          {answer.status === 'ANSWERED' && answer.outstandingCustomers && (
            <div className="ask-result-block">
              <div className="ask-today-grid">
                <div className="customer-balance-box">
                  <span className="inventory-metric-label">Workspace outstanding</span>
                  <strong className="customer-balance-figure tabular">
                    {formatInr(answer.outstandingCustomers.totalOutstandingAmount)}
                  </strong>
                  <span className="customer-balance-note tabular">
                    Across {answer.outstandingCustomers.totalOutstandingCustomers}{' '}
                    {answer.outstandingCustomers.totalOutstandingCustomers === 1
                      ? 'customer'
                      : 'customers'}
                  </span>
                </div>
                <div className="customer-balance-box">
                  <span className="inventory-metric-label">Overdue portion</span>
                  <strong
                    className={`customer-balance-figure tabular ${
                      answer.outstandingCustomers.totalOverdueAmount > 0
                        ? 'adjust-stat-value--error'
                        : ''
                    }`}
                  >
                    {formatInr(answer.outstandingCustomers.totalOverdueAmount)}
                  </strong>
                  <span className="customer-balance-note">
                    Included in workspace outstanding above
                  </span>
                </div>
              </div>

              {answer.outstandingCustomers.customers.length === 0 ? (
                <div className="ask-links-row">
                  <button
                    type="button"
                    className="inv-action-btn"
                    onClick={() => onOpenCustomers(null)}
                  >
                    Open Customers
                  </button>
                </div>
              ) : (
                <>
                  <ul className="ask-overdue-groups">
                    {answer.outstandingCustomers.customers.map((group) => (
                      <li key={group.customerId} className="ask-customer-group">
                        <div className="ask-customer-group-top">
                          <div>
                            <button
                              type="button"
                              className="receipt-inline-btn ask-customer-name-btn"
                              onClick={() => onOpenCustomers(group.customerId)}
                            >
                              {group.customerName}
                            </button>
                            {group.customerPhone && (
                              <span className="sales-picker-meta tabular">
                                {' '}
                                &middot; {group.customerPhone}
                              </span>
                            )}
                          </div>
                          <div className="ask-meta-pills">
                            <span className="inv-status-pill inv-status--low tabular">
                              Outstanding: {formatInr(group.totalOutstanding)}
                            </span>
                            {group.overdueAmount > 0 && (
                              <span className="inv-status-pill inv-status--out tabular">
                                Overdue: {formatInr(group.overdueAmount)}
                              </span>
                            )}
                          </div>
                        </div>

                        <ul className="ask-customer-receipts">
                          {group.receipts.map((receipt) => {
                            const dueText = !receipt.dueDate
                              ? 'No due date'
                              : receipt.dueToday
                                ? 'Due today'
                                : `Due ${formatDateYmd(receipt.dueDate)}`;
                            return (
                              <li key={receipt.saleId} className="ask-receipt-chip-row">
                                <span className="sales-picker-meta tabular">
                                  <strong>{receipt.saleReference}</strong> &middot; Balance{' '}
                                  <strong>{formatInr(receipt.balanceDue)}</strong> &middot;{' '}
                                  {dueText}
                                  {receipt.overdue ? ' (Overdue)' : ''}
                                </span>
                                <button
                                  type="button"
                                  className="inv-action-btn"
                                  onClick={() => onOpenReceipt(receipt.saleId)}
                                >
                                  Open receipt
                                </button>
                              </li>
                            );
                          })}
                        </ul>

                        {group.totalReceiptsForCustomer > group.displayedReceiptsForCustomer && (
                          <p className="overview-truncation-copy tabular">
                            Showing {group.displayedReceiptsForCustomer} of{' '}
                            {group.totalReceiptsForCustomer} open receipts for {group.customerName}
                          </p>
                        )}
                      </li>
                    ))}
                  </ul>

                  <div className="overview-truncation-row">
                    <span className="overview-truncation-copy tabular">
                      Showing {answer.outstandingCustomers.displayedOutstandingCustomers} of{' '}
                      {answer.outstandingCustomers.totalOutstandingCustomers}{' '}
                      {answer.outstandingCustomers.totalOutstandingCustomers === 1
                        ? 'customer'
                        : 'customers'}
                    </span>
                    <button
                      type="button"
                      className="receipt-inline-btn"
                      onClick={() => onOpenCustomers(null)}
                    >
                      Open Customers
                    </button>
                  </div>
                </>
              )}
            </div>
          )}

          {answer.status === 'ANSWERED' && answer.topSellingProducts && (
            <div className="ask-result-block">
              <div className="ask-meta-pills">
                <span className="sales-paid-tag tabular">
                  Period: {formatDateYmd(answer.topSellingProducts.startDate)} –{' '}
                  {formatDateYmd(answer.topSellingProducts.endDate)}
                </span>
                {answer.topSellingProducts.anyTies && (
                  <span className="inv-status-pill inv-status--low">Tied quantities noted</span>
                )}
              </div>

              {answer.topSellingProducts.products.length === 0 ? (
                <div className="ask-links-row">
                  <button type="button" className="inv-action-btn" onClick={onOpenSales}>
                    Open Sales
                  </button>
                  <button
                    type="button"
                    className="inv-action-btn"
                    onClick={() => onOpenInventory()}
                  >
                    Open Inventory
                  </button>
                </div>
              ) : (
                <>
                  <ul className="overview-action-list">
                    {answer.topSellingProducts.products.map((item) => (
                      <li key={item.productId} className="overview-action-row">
                        <div className="overview-action-info">
                          <div className="inventory-title-row">
                            <span className="sales-paid-tag tabular">#{item.rank}</span>
                            <span className="sales-picker-name">{item.name}</span>
                            {item.sku && (
                              <span className="sales-picker-meta tabular">{item.sku}</span>
                            )}
                            {item.tied && (
                              <span className="inv-status-pill inv-status--low">Tied</span>
                            )}
                          </div>
                          <span className="sales-picker-meta tabular">
                            Units sold: <strong>{item.unitsSold}</strong> &middot; Sales value:{' '}
                            <strong>{formatInr(item.salesValue)}</strong>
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

                  {answer.topSellingProducts.totalProductsSold >
                    answer.topSellingProducts.displayedCount && (
                    <div className="overview-truncation-row">
                      <span className="overview-truncation-copy tabular">
                        Showing top {answer.topSellingProducts.displayedCount} of{' '}
                        {answer.topSellingProducts.totalProductsSold} products sold
                      </span>
                      <button
                        type="button"
                        className="receipt-inline-btn"
                        onClick={() => onOpenInventory()}
                      >
                        Open Inventory
                      </button>
                    </div>
                  )}
                </>
              )}
            </div>
          )}
        </article>
      )}
    </section>
  );
}
