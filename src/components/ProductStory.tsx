import { useEffect, useId, useRef, useState } from 'react';
import { DEMO_CONFIG, deriveSaleMetrics, formatRupees } from '../data/demoSale';
import { ReceiptCharacter } from './ReceiptCharacter';

type SceneIndex = 0 | 1 | 2;

interface StoryStepMeta {
  id: string;
  label: string;
  caption: string;
}

const STORY_STEPS: readonly StoryStepMeta[] = [
  {
    id: 'story-scene-sale',
    label: 'Scene 1 · The sale',
    caption: 'One receipt keeps the sale and payment together.',
  },
  {
    id: 'story-scene-stock',
    label: 'Scene 2 · The stock',
    caption: 'Three notebooks sold. Nine left on the shelf.',
  },
  {
    id: 'story-scene-review',
    label: 'Scene 3 · The review',
    caption: 'See exactly why an item needs attention.',
  },
];

// Deterministic spine height offsets (px) so upright notebooks feel tactile on the shelf
const SPINE_TOP_OFFSETS = [2, 6, 3, 8, 1, 5, 3, 7, 2, 5, 2, 6];

function useMediaQuery(query: string): boolean {
  const [matches, setMatches] = useState(() =>
    typeof window !== 'undefined' ? window.matchMedia(query).matches : true,
  );

  useEffect(() => {
    const mql = window.matchMedia(query);
    const onChange = () => setMatches(mql.matches);
    onChange();
    mql.addEventListener('change', onChange);
    return () => mql.removeEventListener('change', onChange);
  }, [query]);

  return matches;
}

function SceneSaleVisual() {
  const metrics = deriveSaleMetrics(DEMO_CONFIG);

  return (
    <div className="receipt-paper" role="group" aria-label="Patel Stores example sale receipt">
      <div className="receipt-serrated receipt-serrated--top" aria-hidden="true" />
      <div className="receipt-body">
        <div className="receipt-header">
          <p className="receipt-shop">{DEMO_CONFIG.shopName}</p>
          <span className="receipt-violet-pill">Sale record</span>
        </div>

        <div className="receipt-line-item">
          <span className="receipt-item-desc">
            {DEMO_CONFIG.saleQuantity} {DEMO_CONFIG.productName} &times;{' '}
            {formatRupees(DEMO_CONFIG.unitPrice)}
          </span>
          <span className="receipt-item-amount tabular">{formatRupees(metrics.saleTotal)}</span>
        </div>

        <dl className="receipt-totals">
          <div className="receipt-total-row">
            <dt>Total</dt>
            <dd className="tabular">{formatRupees(metrics.saleTotal)}</dd>
          </div>
          <div className="receipt-total-row">
            <dt>Received</dt>
            <dd className="tabular">{formatRupees(DEMO_CONFIG.amountReceived)}</dd>
          </div>
          <div className="receipt-total-row receipt-total-row--balance">
            <dt>Balance</dt>
            <dd className="tabular">{formatRupees(metrics.outstandingAmount)}</dd>
          </div>
        </dl>
      </div>
      <div className="receipt-serrated receipt-serrated--bottom" aria-hidden="true" />
    </div>
  );
}

interface SceneStockVisualProps {
  moved: boolean;
}

function SceneStockVisual({ moved }: SceneStockVisualProps) {
  const metrics = deriveSaleMetrics(DEMO_CONFIG);
  const keepCount = DEMO_CONFIG.initialStock - DEMO_CONFIG.saleQuantity;

  return (
    <div className="stock-scene" data-moved={moved ? 'true' : 'false'}>
      <div className="stock-readouts">
        <p className="stock-transition-heading tabular">
          <span>{DEMO_CONFIG.initialStock}</span>
          <span className="stock-arrow" aria-hidden="true">
            {' '}
            &rarr;{' '}
          </span>
          <span className="stock-remaining-num">{metrics.remainingStock}</span>
          <span> on shelf</span>
        </p>
        <p className="stock-threshold-note tabular">
          Low-stock threshold: {DEMO_CONFIG.lowStockThreshold}
        </p>
      </div>

      <div className="shelf-stage" aria-hidden="true">
        <div className="shelf-notebooks">
          {Array.from({ length: DEMO_CONFIG.initialStock }, (_, index) => {
            const isSold = index >= keepCount;
            const offset = SPINE_TOP_OFFSETS[index % SPINE_TOP_OFFSETS.length];
            return (
              <div
                key={index}
                className={`notebook-spine ${isSold ? 'notebook-spine--sold' : 'notebook-spine--kept'}`}
                style={{ '--spine-offset': `${offset}px` } as React.CSSProperties}
              >
                <span className="notebook-binding" />
              </div>
            );
          })}
        </div>
        <div className="shelf-ledge" />
      </div>
    </div>
  );
}

interface SceneReviewVisualProps {
  isOpen: boolean;
  onToggle: () => void;
  onFocusTrigger?: () => void;
}

function SceneReviewVisual({ isOpen, onToggle, onFocusTrigger }: SceneReviewVisualProps) {
  const metrics = deriveSaleMetrics(DEMO_CONFIG);
  const explanationId = useId();

  const explanationText = `This example sale used ${DEMO_CONFIG.saleQuantity} of the ${DEMO_CONFIG.initialStock} notebooks. Stock is now ${metrics.belowThresholdBy} below the threshold.`;

  return (
    <div className="review-scene">
      <div className="review-mascot" aria-hidden="true">
        <ReceiptCharacter />
      </div>

      <div className="review-card">
        <h3 className="review-card-heading">Review {DEMO_CONFIG.productName}</h3>
        <p className="review-card-meta tabular">
          {metrics.remainingStock} on shelf &middot; Threshold {DEMO_CONFIG.lowStockThreshold}
        </p>

        <button
          type="button"
          className="why-disclosure-btn"
          aria-expanded={isOpen}
          aria-controls={explanationId}
          onClick={onToggle}
          onFocus={onFocusTrigger}
        >
          <span>Why this appeared</span>
          <svg
            className={`why-chevron ${isOpen ? 'why-chevron--open' : ''}`}
            width="16"
            height="16"
            viewBox="0 0 16 16"
            fill="none"
            aria-hidden="true"
          >
            <path
              d="m4 6 4 4 4-4"
              stroke="currentColor"
              strokeWidth="1.7"
              strokeLinecap="round"
              strokeLinejoin="round"
            />
          </svg>
        </button>

        <div id={explanationId} className="why-disclosure-panel" hidden={!isOpen}>
          <p className="why-disclosure-text">{explanationText}</p>
        </div>
      </div>
    </div>
  );
}

export function ProductStory() {
  const isDesktop = useMediaQuery('(min-width: 768px)');
  const prefersReducedMotion = useMediaQuery('(prefers-reduced-motion: reduce)');

  const [activeScene, setActiveScene] = useState<SceneIndex>(0);
  const [desktopStockMoved, setDesktopStockMoved] = useState(false);
  const [mobileStockMoved, setMobileStockMoved] = useState(false);
  const [isWhyOpen, setIsWhyOpen] = useState(false);

  const stepRefs = useRef<(HTMLDivElement | null)[]>([]);
  const mobileStockRef = useRef<HTMLDivElement | null>(null);

  // Desktop: sync active scene with the caption closest to the middle of the viewport.
  // Combines IntersectionObserver with rAF scroll calculation so fast scrolls, upward
  // scrolling, and mid-page landings always resolve to the exact scene.
  useEffect(() => {
    if (!isDesktop) return;

    let rafId = 0;

    const resolveActiveScene = () => {
      rafId = 0;
      const viewportMid = window.innerHeight * 0.5;
      let bestIndex: SceneIndex = 0;
      let bestDistance = Number.POSITIVE_INFINITY;

      stepRefs.current.forEach((el, idx) => {
        if (!el) return;
        const rect = el.getBoundingClientRect();
        const elMid = rect.top + rect.height * 0.5;
        const dist = Math.abs(elMid - viewportMid);
        if (dist < bestDistance) {
          bestDistance = dist;
          bestIndex = idx as SceneIndex;
        }
      });

      setActiveScene(bestIndex);
    };

    const scheduleResolve = () => {
      if (rafId) return;
      rafId = window.requestAnimationFrame(resolveActiveScene);
    };

    resolveActiveScene();

    const observer = new IntersectionObserver(scheduleResolve, {
      rootMargin: '-40% 0px -40% 0px',
      threshold: [0, 0.25, 0.5, 0.75, 1],
    });

    stepRefs.current.forEach((el) => {
      if (el) observer.observe(el);
    });

    window.addEventListener('scroll', scheduleResolve, { passive: true });
    window.addEventListener('resize', scheduleResolve, { passive: true });

    return () => {
      observer.disconnect();
      window.removeEventListener('scroll', scheduleResolve);
      window.removeEventListener('resize', scheduleResolve);
      if (rafId) window.cancelAnimationFrame(rafId);
    };
  }, [isDesktop]);

  // Desktop Scene 2: briefly hold the initial 12 notebooks before sliding 3 out
  useEffect(() => {
    if (!isDesktop) return;
    if (activeScene !== 1) {
      setDesktopStockMoved(false);
      return;
    }

    if (prefersReducedMotion) {
      setDesktopStockMoved(true);
      return;
    }

    const timer = window.setTimeout(() => {
      setDesktopStockMoved(true);
    }, 150);

    return () => window.clearTimeout(timer);
  }, [activeScene, isDesktop, prefersReducedMotion]);

  // Mobile Scene 2: slide 3 notebooks out when the stock card enters the viewport
  useEffect(() => {
    if (isDesktop) return;
    if (prefersReducedMotion) {
      setMobileStockMoved(true);
      return;
    }

    const el = mobileStockRef.current;
    if (!el) return;

    const observer = new IntersectionObserver(
      (entries) => {
        for (const entry of entries) {
          if (entry.isIntersecting) {
            setMobileStockMoved(true);
          } else if (entry.boundingClientRect.top > window.innerHeight * 0.85) {
            setMobileStockMoved(false);
          }
        }
      },
      { threshold: 0.35 },
    );

    observer.observe(el);
    return () => observer.disconnect();
  }, [isDesktop, prefersReducedMotion]);

  function handleDesktopDisclosureFocus() {
    if (activeScene === 2) return;
    setActiveScene(2);
    const stepEl = stepRefs.current[2];
    if (stepEl) {
      stepEl.scrollIntoView({
        behavior: prefersReducedMotion ? 'auto' : 'smooth',
        block: 'center',
      });
    }
  }

  return (
    <section id="story" className="story-section" aria-labelledby="story-heading">
      <div className="container story-container">
        <h2 id="story-heading" className="story-heading">
          One sale. See what changes.
        </h2>

        {isDesktop ? (
          <div className="story-desktop-layout">
            <div className="story-captions">
              {STORY_STEPS.map((step, index) => {
                const isActive = activeScene === index;
                return (
                  <div
                    key={step.id}
                    ref={(el) => {
                      stepRefs.current[index] = el;
                    }}
                    className="story-caption-step"
                    data-active={isActive ? 'true' : 'false'}
                  >
                    <p className="story-scene-label">{step.label}</p>
                    <p className="story-caption-text">{step.caption}</p>
                  </div>
                );
              })}
            </div>

            <div className="story-sticky-col">
              <div className="story-stage" data-scene={activeScene}>
                <div
                  className="story-scene-layer"
                  data-visible={activeScene === 0 ? 'true' : 'false'}
                  aria-hidden={activeScene !== 0}
                >
                  <SceneSaleVisual />
                </div>

                <div
                  className="story-scene-layer"
                  data-visible={activeScene === 1 ? 'true' : 'false'}
                  aria-hidden={activeScene !== 1}
                >
                  <SceneStockVisual moved={prefersReducedMotion || desktopStockMoved} />
                </div>

                <div
                  className="story-scene-layer"
                  data-visible={activeScene === 2 ? 'true' : 'false'}
                >
                  <SceneReviewVisual
                    isOpen={isWhyOpen}
                    onToggle={() => setIsWhyOpen((prev) => !prev)}
                    onFocusTrigger={handleDesktopDisclosureFocus}
                  />
                </div>
              </div>
            </div>
          </div>
        ) : (
          <div className="story-mobile-stack">
            <article className="story-mobile-block">
              <header className="story-mobile-caption">
                <p className="story-scene-label">{STORY_STEPS[0].label}</p>
                <p className="story-caption-text">{STORY_STEPS[0].caption}</p>
              </header>
              <div className="story-stage story-stage--mobile" data-scene="0">
                <SceneSaleVisual />
              </div>
            </article>

            <article ref={mobileStockRef} className="story-mobile-block">
              <header className="story-mobile-caption">
                <p className="story-scene-label">{STORY_STEPS[1].label}</p>
                <p className="story-caption-text">{STORY_STEPS[1].caption}</p>
              </header>
              <div className="story-stage story-stage--mobile" data-scene="1">
                <SceneStockVisual moved={prefersReducedMotion || mobileStockMoved} />
              </div>
            </article>

            <article className="story-mobile-block">
              <header className="story-mobile-caption">
                <p className="story-scene-label">{STORY_STEPS[2].label}</p>
                <p className="story-caption-text">{STORY_STEPS[2].caption}</p>
              </header>
              <div className="story-stage story-stage--mobile" data-scene="2">
                <SceneReviewVisual
                  isOpen={isWhyOpen}
                  onToggle={() => setIsWhyOpen((prev) => !prev)}
                />
              </div>
            </article>
          </div>
        )}
      </div>
    </section>
  );
}
