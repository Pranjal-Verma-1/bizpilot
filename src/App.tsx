import { useCallback, useEffect, useLayoutEffect, useRef, useState, type MouseEvent } from 'react';
import { DEMO_CONFIG } from './data/demoSale';
import { BizPilotLogo } from './components/BizPilotLogo';
import { FaqSection } from './components/FaqSection';
import { ProductStory } from './components/ProductStory';
import { ReceiptCharacter } from './components/ReceiptCharacter';
import { ShopDemoPanel } from './components/ShopDemoPanel';
import { ShopQuestions } from './components/ShopQuestions';
import { WorkspaceApp, type WorkspaceRoute } from './components/WorkspaceApp';

function parseWorkspaceRoute(pathname: string, notice?: string): WorkspaceRoute | null {
  const normalized = pathname.replace(/\/+$/, '') || '/';
  if (normalized === '/demo') {
    return { kind: 'demo' };
  }
  if (normalized === '/workspace') {
    return { kind: 'entry' };
  }
  if (normalized === '/login') {
    return { kind: 'login', notice };
  }
  if (normalized === '/register') {
    return { kind: 'register' };
  }
  if (normalized === '/setup') {
    return { kind: 'setup' };
  }
  if (normalized.startsWith('/workspaces/')) {
    const workspaceId = normalized.slice('/workspaces/'.length).trim();
    if (workspaceId && !workspaceId.includes('/')) {
      return { kind: 'workspace', workspaceId };
    }
  }
  return null;
}

export function App() {
  const [pathname, setPathname] = useState<string>(() => window.location.pathname);
  const [routeNotice, setRouteNotice] = useState<string | undefined>(undefined);

  const navigate = useCallback(
    (nextPath: string, options?: { replace?: boolean; notice?: string }) => {
      setRouteNotice(options?.notice);
      if (options?.replace) {
        window.history.replaceState(null, '', nextPath);
      } else {
        window.history.pushState(null, '', nextPath);
      }
      setPathname(window.location.pathname);
      window.scrollTo({ top: 0, behavior: 'auto' });
    },
    [],
  );

  useEffect(() => {
    const onPopState = () => {
      setRouteNotice(undefined);
      setPathname(window.location.pathname);
    };
    window.addEventListener('popstate', onPopState);
    return () => window.removeEventListener('popstate', onPopState);
  }, []);

  const workspaceRoute = parseWorkspaceRoute(pathname, routeNotice);

  const stageRef = useRef<HTMLDivElement>(null);
  const mascotRef = useRef<HTMLSpanElement>(null);
  const [bubbleX, setBubbleX] = useState<number | null>(null);

  useLayoutEffect(() => {
    if (workspaceRoute) return;
    const stageEl = stageRef.current;
    const mascotEl = mascotRef.current;
    if (!stageEl || !mascotEl) return;

    const updatePosition = () => {
      const stageRect = stageEl.getBoundingClientRect();
      const mascotRect = mascotEl.getBoundingClientRect();
      const relativeCenter = mascotRect.left - stageRect.left + mascotRect.width * 0.42;
      setBubbleX(Math.round(relativeCenter));
    };

    updatePosition();

    const observer = new ResizeObserver(updatePosition);
    observer.observe(stageEl);
    observer.observe(mascotEl);
    window.addEventListener('resize', updatePosition);

    return () => {
      observer.disconnect();
      window.removeEventListener('resize', updatePosition);
    };
  }, [workspaceRoute]);

  if (workspaceRoute) {
    return <WorkspaceApp route={workspaceRoute} onNavigate={navigate} />;
  }

  function scrollToSection(
    event: MouseEvent<HTMLAnchorElement>,
    sectionId: string,
    headingId: string,
  ) {
    event.preventDefault();
    const targetSection = document.getElementById(sectionId);
    const targetHeading = document.getElementById(headingId);
    if (!targetSection) return;

    const prefersReducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    targetSection.scrollIntoView({
      behavior: prefersReducedMotion ? 'auto' : 'smooth',
      block: 'start',
    });

    window.history.replaceState(null, '', `#${sectionId}`);
    if (targetHeading) {
      targetHeading.focus({ preventScroll: true });
    }
  }

  function scrollToPreview(event: MouseEvent<HTMLAnchorElement>) {
    scrollToSection(event, 'demo', 'demo-heading');
  }

  function handleOpenWorkspace(event: MouseEvent<HTMLAnchorElement>) {
    event.preventDefault();
    navigate('/workspace');
  }

  function handleOpenDemo(event: MouseEvent<HTMLAnchorElement>) {
    event.preventDefault();
    navigate('/demo');
  }

  return (
    <div id="top" className="page-shell">
      <a href="#main-content" className="skip-link">
        Skip to main content
      </a>

      <header className="site-header">
        <nav className="site-nav" aria-label="Primary">
          <a href="#top" className="brand-link" aria-label="BizPilot home">
            <BizPilotLogo />
          </a>

          <div className="nav-actions">
            <a href="#demo" className="nav-anchor" onClick={scrollToPreview}>
              Preview
            </a>
            <a
              href="/workspace"
              className="nav-anchor nav-anchor--workspace"
              onClick={handleOpenWorkspace}
            >
              Open workspace
            </a>
            <a href="/demo" className="pill-cta pill-cta--nav" onClick={handleOpenDemo}>
              Try live demo
            </a>
          </div>
        </nav>
      </header>

      <main id="main-content" tabIndex={-1}>
        <section className="hero-section" aria-labelledby="hero-heading">
          <div className="container hero-container">
            <div
              ref={stageRef}
              className="hero-stage"
              style={
                bubbleX !== null
                  ? ({ '--bubble-x': `${bubbleX}px` } as React.CSSProperties)
                  : undefined
              }
            >
              <p className="speech-bubble">
                <span>Let’s check the shelf.</span>
              </p>

              <h1 id="hero-heading" className="hero-headline">
                <span className="hero-line-1">
                  <span className="hero-line-1-text">Your shop,</span>
                  <span ref={mascotRef} className="hero-mascot-slot" aria-hidden="true">
                    <ReceiptCharacter />
                  </span>
                </span>
                <span className="hero-line-2">at a glance.</span>
              </h1>
            </div>

            <div className="hero-bottom">
              <p className="hero-subtitle">
                See what sold, what’s running low, and who still owes you.
              </p>

              <div className="hero-cta-wrap">
                <div className="hero-cta-dock">
                  <span className="hero-cta-context">{DEMO_CONFIG.shopName}</span>
                  <a href="/demo" className="pill-cta pill-cta--hero" onClick={handleOpenDemo}>
                    <span>Try live demo</span>
                    <svg
                      className="cta-arrow"
                      width="16"
                      height="16"
                      viewBox="0 0 16 16"
                      fill="none"
                      aria-hidden="true"
                    >
                      <path
                        d="M3.5 8h9m0 0-3.5-3.5M12.5 8 9 11.5"
                        stroke="currentColor"
                        strokeWidth="1.6"
                        strokeLinecap="round"
                        strokeLinejoin="round"
                      />
                    </svg>
                  </a>
                </div>
                <a href="#demo" className="hero-preview-link" onClick={scrollToPreview}>
                  Try a sale preview below ↓
                </a>
              </div>
            </div>
          </div>
        </section>

        <section id="demo" className="violet-band" aria-labelledby="demo-heading">
          <div className="violet-transition" aria-hidden="true" />
          <div className="container preview-container">
            <ShopDemoPanel onOpenFullDemo={handleOpenDemo} />
          </div>
        </section>

        <ProductStory />

        <ShopQuestions />

        <FaqSection />
      </main>

      <footer className="site-footer">
        <div className="container footer-inner">
          <a href="#top" className="brand-link" aria-label="BizPilot home">
            <BizPilotLogo />
          </a>

          <nav className="footer-nav" aria-label="Footer">
            <a href="/demo" className="footer-link" onClick={handleOpenDemo}>
              Try live demo
            </a>
            <a
              href="#demo"
              className="footer-link"
              onClick={(e) => scrollToSection(e, 'demo', 'demo-heading')}
            >
              Preview
            </a>
            <a
              href="#shop-questions"
              className="footer-link"
              onClick={(e) => scrollToSection(e, 'shop-questions', 'shop-questions-heading')}
            >
              Shop questions
            </a>
            <a
              href="#faq"
              className="footer-link"
              onClick={(e) => scrollToSection(e, 'faq', 'faq-heading')}
            >
              FAQ
            </a>
            <a href="/workspace" className="footer-link" onClick={handleOpenWorkspace}>
              Open workspace
            </a>
          </nav>
        </div>
      </footer>
    </div>
  );
}

export default App;
