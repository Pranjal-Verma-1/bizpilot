import { useCallback, useEffect, useId, useRef, useState, type FormEvent } from 'react';
import {
  api,
  ApiClientError,
  DEMO_WORKSPACE_ID,
  type AuthSessionResponse,
  type WorkspaceDetail,
} from '../api/client';
import { useRetryCooldown } from '../api/useRetryCooldown';
import { BizPilotLogo } from './BizPilotLogo';
import { AskBizPilotCard } from './AskBizPilotCard';
import { CustomersSection } from './CustomersSection';
import { InventorySection, type InventoryInitialAction } from './InventorySection';
import { OverviewSection } from './OverviewSection';
import { SalesSection } from './SalesSection';
import { SuppliersSection } from './SuppliersSection';

type WorkspaceTab = 'overview' | 'inventory' | 'sales' | 'customers' | 'suppliers';

function readTabFromSearch(): WorkspaceTab {
  if (typeof window === 'undefined') return 'overview';
  const tab = new URLSearchParams(window.location.search).get('tab');
  if (tab === 'inventory') return 'inventory';
  if (tab === 'sales') return 'sales';
  if (tab === 'customers') return 'customers';
  if (tab === 'suppliers') return 'suppliers';
  return 'overview';
}

export type WorkspaceRoute =
  | { kind: 'demo' }
  | { kind: 'entry' }
  | { kind: 'login'; notice?: string }
  | { kind: 'register' }
  | { kind: 'setup' }
  | { kind: 'workspace'; workspaceId: string };

interface WorkspaceAppProps {
  route: WorkspaceRoute;
  onNavigate: (path: string, options?: { replace?: boolean; notice?: string }) => void;
}

export function WorkspaceApp({ route, onNavigate }: WorkspaceAppProps) {
  const [session, setSession] = useState<AuthSessionResponse | null>(null);
  const [workspace, setWorkspace] = useState<WorkspaceDetail | null>(null);
  const [statusMessage, setStatusMessage] = useState<string>(
    route.kind === 'login' && route.notice ? route.notice : '',
  );
  const [errorMessage, setErrorMessage] = useState<string>('');
  const [accessDeniedMessage, setAccessDeniedMessage] = useState<string>('');
  const [isLoading, setIsLoading] = useState<boolean>(
    route.kind === 'demo' ||
      route.kind === 'entry' ||
      route.kind === 'setup' ||
      route.kind === 'workspace',
  );
  const isDemoMode = route.kind === 'demo';

  // Form states
  const [fullName, setFullName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [businessName, setBusinessName] = useState('');
  const [itemsTracked, setItemsTracked] = useState(0);
  const [activeTab, setActiveTab] = useState<WorkspaceTab>(readTabFromSearch);
  const [requestedReceiptId, setRequestedReceiptId] = useState<string | null>(null);
  const [requestedCustomerId, setRequestedCustomerId] = useState<string | null>(null);
  const [requestedSupplierId, setRequestedSupplierId] = useState<string | null>(null);
  const [suppliersRefreshKey, setSuppliersRefreshKey] = useState(0);
  const [inventoryInitialAction, setInventoryInitialAction] =
    useState<InventoryInitialAction | null>(null);
  const [overviewRefreshVersion, setOverviewRefreshVersion] = useState(0);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const authCooldownKey =
    route.kind === 'login' ? `login:${email.trim().toLowerCase()}` : route.kind;
  const { cooldownSeconds, startCooldown, clearCooldown } = useRetryCooldown(authCooldownKey);

  const headingRef = useRef<HTMLHeadingElement>(null);

  const bumpOverviewRefresh = useCallback(() => {
    setOverviewRefreshVersion((prev) => prev + 1);
  }, []);

  const selectTab = useCallback((nextTab: WorkspaceTab) => {
    setActiveTab(nextTab);
    if (typeof window !== 'undefined') {
      const url = new URL(window.location.href);
      if (nextTab === 'overview') {
        url.searchParams.delete('tab');
      } else {
        url.searchParams.set('tab', nextTab);
      }
      window.history.replaceState(null, '', url.pathname + url.search);
    }
  }, []);

  const handleOpenInventory = useCallback(
    (options?: InventoryInitialAction) => {
      if (options) {
        setInventoryInitialAction(options);
      }
      selectTab('inventory');
    },
    [selectTab],
  );

  const handleOpenReceiptInSales = useCallback(
    (saleId: string) => {
      setRequestedReceiptId(saleId);
      selectTab('sales');
    },
    [selectTab],
  );

  const handleOpenCustomerInLedger = useCallback(
    (customerId?: string | null) => {
      if (customerId) {
        setRequestedCustomerId(customerId);
      }
      selectTab('customers');
    },
    [selectTab],
  );

  const handleOpenSupplierInDirectory = useCallback(
    (supplierId?: string | null) => {
      if (supplierId) {
        setRequestedSupplierId(supplierId);
      }
      selectTab('suppliers');
    },
    [selectTab],
  );

  useEffect(() => {
    setErrorMessage('');
    setAccessDeniedMessage('');
    if (route.kind !== 'login') {
      clearCooldown();
    }
    if (route.kind === 'login' && route.notice) {
      setStatusMessage(route.notice);
    } else if (route.kind !== 'login') {
      setStatusMessage('');
    }
  }, [route, clearCooldown]);

  // Entry resolver (/workspace), setup guard (/setup), and workspace loader (/workspaces/:id)
  useEffect(() => {
    let cancelled = false;

    async function loadRoute() {
      if (route.kind === 'login' || route.kind === 'register') {
        setIsLoading(false);
        return;
      }

      setIsLoading(true);
      try {
        if (route.kind === 'demo') {
          const detail = await api.getWorkspaceById(DEMO_WORKSPACE_ID);
          if (cancelled) return;
          setSession(null);
          setWorkspace(detail);
          setItemsTracked(detail.itemsTracked);
          setIsLoading(false);
          return;
        }

        if (route.kind === 'entry') {
          const current = await api.getSession();
          if (cancelled) return;
          setSession(current);
          if (current.workspace) {
            onNavigate(`/workspaces/${current.workspace.id}`, { replace: true });
          } else {
            onNavigate('/setup', { replace: true });
          }
          return;
        }

        if (route.kind === 'setup') {
          const current = await api.getSession();
          if (cancelled) return;
          setSession(current);
          if (current.workspace) {
            onNavigate(`/workspaces/${current.workspace.id}`, { replace: true });
          } else {
            setIsLoading(false);
          }
          return;
        }

        if (route.kind === 'workspace') {
          const [current, detail] = await Promise.all([
            api.getSession(),
            api.getWorkspaceById(route.workspaceId),
          ]);
          if (cancelled) return;
          setSession(current);
          setWorkspace(detail);
          setItemsTracked(detail.itemsTracked);
          setIsLoading(false);
        }
      } catch (err) {
        if (cancelled) return;
        if (err instanceof ApiClientError) {
          if (err.status === 401) {
            setSession(null);
            setWorkspace(null);
            const expiredMsg =
              err.code === 'SESSION_EXPIRED'
                ? 'Your session has expired. Please sign in again.'
                : 'Please sign in to open your workspace.';
            onNavigate('/login', { replace: true, notice: expiredMsg });
            return;
          }
          if (err.status === 403 || err.status === 404) {
            setWorkspace(null);
            setAccessDeniedMessage(err.message);
            setIsLoading(false);
            return;
          }
          setErrorMessage(err.message);
        } else {
          setErrorMessage('Unable to reach the BizPilot server.');
        }
        setIsLoading(false);
      }
    }

    loadRoute();
    return () => {
      cancelled = true;
    };
  }, [route, onNavigate]);

  useEffect(() => {
    if (!isLoading) {
      headingRef.current?.focus({ preventScroll: true });
    }
  }, [isLoading, route.kind, accessDeniedMessage]);

  async function handleRegister(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (isSubmitting || cooldownSeconds > 0) return;
    setErrorMessage('');
    setStatusMessage('');
    setIsSubmitting(true);

    try {
      const created = await api.register({ fullName, email, password });
      clearCooldown();
      setSession(created);
      setPassword('');
      onNavigate('/setup');
    } catch (err) {
      if (err instanceof ApiClientError && err.status === 429) {
        startCooldown(err.retryAfterSeconds ?? 15);
      }
      setErrorMessage(
        err instanceof ApiClientError
          ? err.message
          : 'Could not create your account. Please try again.',
      );
    } finally {
      setIsSubmitting(false);
    }
  }

  async function handleLogin(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (isSubmitting || cooldownSeconds > 0) return;
    const attemptCooldownKey = `login:${email.trim().toLowerCase()}`;
    setErrorMessage('');
    setStatusMessage('');
    setIsSubmitting(true);

    try {
      const loggedIn = await api.login({ email, password });
      clearCooldown(attemptCooldownKey);
      setSession(loggedIn);
      setPassword('');
      if (loggedIn.workspace) {
        onNavigate(`/workspaces/${loggedIn.workspace.id}`);
      } else {
        onNavigate('/setup');
      }
    } catch (err) {
      if (err instanceof ApiClientError && err.status === 429) {
        startCooldown(err.retryAfterSeconds ?? 15, attemptCooldownKey);
      }
      setErrorMessage(
        err instanceof ApiClientError ? err.message : 'Could not sign in. Please try again.',
      );
    } finally {
      setIsSubmitting(false);
    }
  }

  async function handleCreateWorkspace(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (isSubmitting) return;
    setErrorMessage('');
    setStatusMessage('');
    setIsSubmitting(true);

    try {
      const created = await api.createWorkspace(businessName);
      setWorkspace(created);
      setSession((prev) =>
        prev
          ? {
              ...prev,
              workspace: {
                id: created.id,
                businessName: created.businessName,
                createdAt: created.createdAt,
              },
            }
          : prev,
      );
      onNavigate(`/workspaces/${created.id}`);
    } catch (err) {
      if (err instanceof ApiClientError && err.status === 401) {
        onNavigate('/login', {
          replace: true,
          notice: 'Your session has expired. Please sign in again.',
        });
        return;
      }
      setErrorMessage(
        err instanceof ApiClientError
          ? err.message
          : 'Could not create your workspace. Please try again.',
      );
    } finally {
      setIsSubmitting(false);
    }
  }

  async function handleLogout() {
    if (isSubmitting) return;
    setIsSubmitting(true);
    try {
      await api.logout();
    } catch {
      // Clear local session state even if cookie was already expired
    } finally {
      setSession(null);
      setWorkspace(null);
      setBusinessName('');
      setPassword('');
      setIsSubmitting(false);
      onNavigate('/login', { replace: true, notice: 'You have signed out.' });
    }
  }

  async function handleGoToOwnWorkspace() {
    if (isSubmitting) return;
    setErrorMessage('');
    setIsSubmitting(true);
    try {
      const current = await api.getCurrentWorkspace();
      onNavigate(`/workspaces/${current.id}`);
    } catch (err) {
      if (err instanceof ApiClientError && err.status === 404) {
        onNavigate('/setup');
        return;
      }
      if (err instanceof ApiClientError && err.status === 401) {
        onNavigate('/login', {
          replace: true,
          notice: 'Your session has expired. Please sign in again.',
        });
        return;
      }
      onNavigate('/workspace');
    } finally {
      setIsSubmitting(false);
    }
  }

  const handleSessionExpired = useCallback(() => {
    if (route.kind === 'demo') return;
    setSession(null);
    setWorkspace(null);
    onNavigate('/login', {
      replace: true,
      notice: 'Your session has expired. Please sign in again.',
    });
  }, [onNavigate, route.kind]);

  const nameId = useId();
  const emailId = useId();
  const passwordId = useId();
  const businessId = useId();

  return (
    <div className="page-shell workspace-shell">
      <a href="#workspace-main" className="skip-link">
        Skip to workspace content
      </a>

      <header className="site-header workspace-header">
        <nav className="site-nav workspace-nav" aria-label="Workspace navigation">
          <a
            href="/"
            className="brand-link"
            onClick={(e) => {
              e.preventDefault();
              onNavigate('/');
            }}
          >
            <BizPilotLogo />
          </a>

          <div className="nav-actions">
            <a
              href="/"
              className="nav-anchor nav-anchor--always"
              onClick={(e) => {
                e.preventDefault();
                onNavigate('/');
              }}
            >
              Back to landing
            </a>

            {isDemoMode ? (
              <>
                <a
                  href="/login"
                  className="nav-anchor nav-anchor--always"
                  onClick={(e) => {
                    e.preventDefault();
                    onNavigate('/login');
                  }}
                >
                  Sign in
                </a>
                <a
                  href="/register"
                  className="pill-cta pill-cta--nav"
                  onClick={(e) => {
                    e.preventDefault();
                    onNavigate('/register');
                  }}
                >
                  Create your own workspace
                </a>
              </>
            ) : (
              session &&
              (route.kind === 'workspace' || route.kind === 'setup') && (
                <button
                  type="button"
                  className="pill-cta pill-cta--outline"
                  onClick={handleLogout}
                  disabled={isSubmitting}
                >
                  Sign out
                </button>
              )
            )}
          </div>
        </nav>
      </header>

      <main id="workspace-main" className="workspace-main" tabIndex={-1}>
        <div className="container workspace-container">
          {isLoading ? (
            <section className="auth-card" aria-busy="true">
              <h1 ref={headingRef} tabIndex={-1} className="auth-title">
                Opening your workspace…
              </h1>
              <p className="auth-subtitle">Checking your BizPilot session.</p>
            </section>
          ) : route.kind === 'register' ? (
            <section className="auth-card" aria-labelledby="register-heading">
              <h1 id="register-heading" ref={headingRef} tabIndex={-1} className="auth-title">
                Create your BizPilot account
              </h1>
              <p className="auth-subtitle">
                Start with your owner account, then name your shop workspace.
              </p>

              {(errorMessage || cooldownSeconds > 0) && (
                <div className="form-alert form-alert--error" role="alert">
                  <p>
                    {errorMessage || 'Too many attempts.'}
                    {cooldownSeconds > 0 ? ` Try again in ${cooldownSeconds}s.` : ''}
                  </p>
                </div>
              )}

              <form className="auth-form" onSubmit={handleRegister}>
                <div className="form-field">
                  <label htmlFor={nameId}>Full name</label>
                  <input
                    id={nameId}
                    name="fullName"
                    type="text"
                    autoComplete="name"
                    required
                    maxLength={120}
                    value={fullName}
                    onChange={(e) => setFullName(e.target.value)}
                    placeholder="e.g. Rajesh Patel"
                  />
                </div>

                <div className="form-field">
                  <label htmlFor={emailId}>Email address</label>
                  <input
                    id={emailId}
                    name="email"
                    type="email"
                    autoComplete="email"
                    autoCapitalize="none"
                    autoCorrect="off"
                    spellCheck={false}
                    required
                    value={email}
                    onChange={(e) => {
                      const nextEmail = e.target.value;
                      if (nextEmail.trim().toLowerCase() !== email.trim().toLowerCase()) {
                        setErrorMessage('');
                      }
                      setEmail(nextEmail);
                    }}
                    placeholder="you@shop.in"
                  />
                </div>

                <div className="form-field">
                  <label htmlFor={passwordId}>Password</label>
                  <div className="password-input-row">
                    <input
                      id={passwordId}
                      name="password"
                      type={showPassword ? 'text' : 'password'}
                      autoComplete="new-password"
                      required
                      minLength={8}
                      maxLength={128}
                      value={password}
                      onChange={(e) => setPassword(e.target.value)}
                      placeholder="At least 8 characters"
                    />
                    <button
                      type="button"
                      className="password-toggle"
                      aria-pressed={showPassword}
                      onClick={() => setShowPassword((prev) => !prev)}
                    >
                      {showPassword ? 'Hide' : 'Show'}
                    </button>
                  </div>
                </div>

                <button
                  type="submit"
                  className="pill-cta auth-submit"
                  disabled={isSubmitting || cooldownSeconds > 0}
                >
                  {isSubmitting
                    ? 'Creating account…'
                    : cooldownSeconds > 0
                      ? `Wait ${cooldownSeconds}s`
                      : 'Create account'}
                </button>
              </form>

              <p className="auth-switch">
                Already have an account?{' '}
                <a
                  href="/login"
                  className="auth-switch-link"
                  onClick={(e) => {
                    e.preventDefault();
                    onNavigate('/login');
                  }}
                >
                  Sign in
                </a>
              </p>
            </section>
          ) : route.kind === 'login' ? (
            <section className="auth-card" aria-labelledby="login-heading">
              <h1 id="login-heading" ref={headingRef} tabIndex={-1} className="auth-title">
                Sign in to BizPilot
              </h1>
              <p className="auth-subtitle">Return directly to your saved shop workspace.</p>

              {statusMessage && (
                <div className="form-alert form-alert--info" role="status">
                  <p>{statusMessage}</p>
                </div>
              )}

              {(errorMessage || cooldownSeconds > 0) && (
                <div className="form-alert form-alert--error" role="alert">
                  <p>
                    {errorMessage || 'Too many attempts.'}
                    {cooldownSeconds > 0 ? ` Try again in ${cooldownSeconds}s.` : ''}
                  </p>
                </div>
              )}

              <form className="auth-form" onSubmit={handleLogin}>
                <div className="form-field">
                  <label htmlFor={emailId}>Email address</label>
                  <input
                    id={emailId}
                    name="email"
                    type="email"
                    autoComplete="username"
                    autoCapitalize="none"
                    autoCorrect="off"
                    spellCheck={false}
                    required
                    value={email}
                    onChange={(e) => {
                      const nextEmail = e.target.value;
                      if (nextEmail.trim().toLowerCase() !== email.trim().toLowerCase()) {
                        setErrorMessage('');
                      }
                      setEmail(nextEmail);
                    }}
                    placeholder="you@shop.in"
                  />
                </div>

                <div className="form-field">
                  <label htmlFor={passwordId}>Password</label>
                  <div className="password-input-row">
                    <input
                      id={passwordId}
                      name="password"
                      type={showPassword ? 'text' : 'password'}
                      autoComplete="current-password"
                      required
                      value={password}
                      onChange={(e) => setPassword(e.target.value)}
                      placeholder="Enter your password"
                    />
                    <button
                      type="button"
                      className="password-toggle"
                      aria-pressed={showPassword}
                      onClick={() => setShowPassword((prev) => !prev)}
                    >
                      {showPassword ? 'Hide' : 'Show'}
                    </button>
                  </div>
                </div>

                <button
                  type="submit"
                  className="pill-cta auth-submit"
                  disabled={isSubmitting || cooldownSeconds > 0}
                >
                  {isSubmitting
                    ? 'Signing in…'
                    : cooldownSeconds > 0
                      ? `Wait ${cooldownSeconds}s`
                      : 'Sign in'}
                </button>
              </form>

              <p className="auth-switch">
                New to BizPilot?{' '}
                <a
                  href="/register"
                  className="auth-switch-link"
                  onClick={(e) => {
                    e.preventDefault();
                    onNavigate('/register');
                  }}
                >
                  Create an account
                </a>
              </p>
            </section>
          ) : route.kind === 'setup' ? (
            <section className="auth-card" aria-labelledby="setup-heading">
              <h1 id="setup-heading" ref={headingRef} tabIndex={-1} className="auth-title">
                Name your business workspace
              </h1>
              <p className="auth-subtitle">
                Signed in as <strong>{session?.user.fullName}</strong> ({session?.user.email}).
                Create your empty shop workspace to get started.
              </p>

              {(errorMessage || cooldownSeconds > 0) && (
                <div className="form-alert form-alert--error" role="alert">
                  <p>
                    {errorMessage || 'Too many attempts.'}
                    {cooldownSeconds > 0 ? ` Try again in ${cooldownSeconds}s.` : ''}
                  </p>
                </div>
              )}

              <form className="auth-form" onSubmit={handleCreateWorkspace}>
                <div className="form-field">
                  <label htmlFor={businessId}>Business name</label>
                  <input
                    id={businessId}
                    name="businessName"
                    type="text"
                    required
                    maxLength={140}
                    value={businessName}
                    onChange={(e) => setBusinessName(e.target.value)}
                    placeholder="e.g. Mehta Stationery"
                  />
                </div>

                <button type="submit" className="pill-cta auth-submit" disabled={isSubmitting}>
                  {isSubmitting ? 'Creating workspace…' : 'Create workspace'}
                </button>
              </form>
            </section>
          ) : accessDeniedMessage ? (
            <section className="auth-card" aria-labelledby="denied-heading">
              <h1 id="denied-heading" ref={headingRef} tabIndex={-1} className="auth-title">
                Workspace access restricted
              </h1>
              <p className="auth-subtitle">{accessDeniedMessage}</p>
              <div className="workspace-denied-actions">
                <button
                  type="button"
                  className="pill-cta"
                  onClick={handleGoToOwnWorkspace}
                  disabled={isSubmitting}
                >
                  Go to my workspace
                </button>
              </div>
            </section>
          ) : (
            <section className="workspace-dashboard" aria-labelledby="workspace-heading">
              {isDemoMode && (
                <div className="demo-mode-banner" role="region" aria-label="Demo mode notice">
                  <div className="demo-mode-copy">
                    <div className="demo-mode-badge-row">
                      <span className="inv-status-pill inv-status--low">Demo mode · Read-only</span>
                      <span className="demo-mode-headline">Exploring Patel Stores sample workspace</span>
                    </div>
                    <p className="demo-mode-desc">
                      Browse live inventory, credit sales receipts, customer balances, suppliers, and
                      deterministic Ask BizPilot reports. Editing records, adding stock, recording
                      sales, and live Gemini free-text AI are disabled in Demo mode—create your own
                      free workspace to unlock full business management.
                    </p>
                  </div>
                  <div className="demo-mode-actions">
                    <button
                      type="button"
                      className="pill-cta"
                      onClick={() => onNavigate('/register')}
                    >
                      Create your own workspace
                    </button>
                    <button
                      type="button"
                      className="pill-cta pill-cta--outline"
                      onClick={() => onNavigate('/')}
                    >
                      Back to landing page
                    </button>
                  </div>
                </div>
              )}

              <div className="workspace-banner">
                <div>
                  <p className="workspace-owner-line">
                    Owner: <strong>{workspace?.ownerName}</strong> ({workspace?.ownerEmail})
                  </p>
                  <h1 id="workspace-heading" ref={headingRef} tabIndex={-1} className="workspace-title">
                    {workspace?.businessName}
                  </h1>
                </div>
                <div className="workspace-banner-meta">
                  <span className="workspace-count-pill tabular">
                    Items tracked: <strong>{itemsTracked}</strong>
                  </span>
                </div>
              </div>

              {workspace && (
                <>
                  <div className="workspace-tabs" role="tablist" aria-label="Workspace views">
                    <button
                      type="button"
                      role="tab"
                      id="tab-overview"
                      aria-selected={activeTab === 'overview'}
                      aria-controls="panel-overview"
                      className={`workspace-tab ${activeTab === 'overview' ? 'workspace-tab--active' : ''}`}
                      onClick={() => selectTab('overview')}
                    >
                      Overview
                    </button>
                    <button
                      type="button"
                      role="tab"
                      id="tab-inventory"
                      aria-selected={activeTab === 'inventory'}
                      aria-controls="panel-inventory"
                      className={`workspace-tab ${activeTab === 'inventory' ? 'workspace-tab--active' : ''}`}
                      onClick={() => selectTab('inventory')}
                    >
                      Inventory
                    </button>
                    <button
                      type="button"
                      role="tab"
                      id="tab-sales"
                      aria-selected={activeTab === 'sales'}
                      aria-controls="panel-sales"
                      className={`workspace-tab ${activeTab === 'sales' ? 'workspace-tab--active' : ''}`}
                      onClick={() => selectTab('sales')}
                    >
                      Sales
                    </button>
                    <button
                      type="button"
                      role="tab"
                      id="tab-customers"
                      aria-selected={activeTab === 'customers'}
                      aria-controls="panel-customers"
                      className={`workspace-tab ${activeTab === 'customers' ? 'workspace-tab--active' : ''}`}
                      onClick={() => selectTab('customers')}
                    >
                      Customers
                    </button>
                    <button
                      type="button"
                      role="tab"
                      id="tab-suppliers"
                      aria-selected={activeTab === 'suppliers'}
                      aria-controls="panel-suppliers"
                      className={`workspace-tab ${activeTab === 'suppliers' ? 'workspace-tab--active' : ''}`}
                      onClick={() => selectTab('suppliers')}
                    >
                      Suppliers
                    </button>
                  </div>

                  {activeTab === 'overview' ? (
                    <div
                      id="panel-overview"
                      role="tabpanel"
                      aria-labelledby="tab-overview"
                      className="overview-stack"
                    >
                      <OverviewSection
                        workspaceId={workspace.id}
                        refreshVersion={overviewRefreshVersion}
                        onOpenInventory={handleOpenInventory}
                        onOpenSales={() => selectTab('sales')}
                        onOpenCustomers={() => selectTab('customers')}
                        onOpenReceipt={handleOpenReceiptInSales}
                        onSessionExpired={handleSessionExpired}
                      />
                      <AskBizPilotCard
                        workspaceId={workspace.id}
                        demoMode={isDemoMode}
                        onOpenInventory={handleOpenInventory}
                        onOpenSales={() => selectTab('sales')}
                        onOpenCustomers={handleOpenCustomerInLedger}
                        onOpenSupplier={handleOpenSupplierInDirectory}
                        onOpenReceipt={handleOpenReceiptInSales}
                        onSessionExpired={handleSessionExpired}
                      />
                    </div>
                  ) : activeTab === 'inventory' ? (
                    <div id="panel-inventory" role="tabpanel" aria-labelledby="tab-inventory">
                      <InventorySection
                        workspaceId={workspace.id}
                        readOnlyDemo={isDemoMode}
                        suppliersRefreshKey={suppliersRefreshKey}
                        initialAction={inventoryInitialAction}
                        onInitialActionHandled={() => setInventoryInitialAction(null)}
                        onInventoryChanged={bumpOverviewRefresh}
                        onOpenSupplier={handleOpenSupplierInDirectory}
                        onCountChange={setItemsTracked}
                        onSessionExpired={handleSessionExpired}
                      />
                    </div>
                  ) : activeTab === 'sales' ? (
                    <div id="panel-sales" role="tabpanel" aria-labelledby="tab-sales">
                      <SalesSection
                        workspaceId={workspace.id}
                        businessName={workspace.businessName}
                        readOnlyDemo={isDemoMode}
                        initialReceiptId={requestedReceiptId}
                        onReceiptOpened={() => setRequestedReceiptId(null)}
                        onNavigateToCustomers={handleOpenCustomerInLedger}
                        onSaleCompleted={() => {
                          bumpOverviewRefresh();
                          api
                            .getWorkspaceById(workspace.id)
                            .then((detail) => setItemsTracked(detail.itemsTracked))
                            .catch(() => {});
                        }}
                        onSessionExpired={handleSessionExpired}
                      />
                    </div>
                  ) : activeTab === 'customers' ? (
                    <div id="panel-customers" role="tabpanel" aria-labelledby="tab-customers">
                      <CustomersSection
                        workspaceId={workspace.id}
                        readOnlyDemo={isDemoMode}
                        initialCustomerId={requestedCustomerId}
                        onCustomerOpened={() => setRequestedCustomerId(null)}
                        onOpenReceipt={handleOpenReceiptInSales}
                        onPaymentRecorded={bumpOverviewRefresh}
                        onSessionExpired={handleSessionExpired}
                      />
                    </div>
                  ) : (
                    <div id="panel-suppliers" role="tabpanel" aria-labelledby="tab-suppliers">
                      <SuppliersSection
                        workspaceId={workspace.id}
                        readOnlyDemo={isDemoMode}
                        initialSupplierId={requestedSupplierId}
                        onSupplierOpened={() => setRequestedSupplierId(null)}
                        onOpenInventoryProduct={(productId, sku) =>
                          handleOpenInventory({ focusProductId: productId, focusSku: sku })
                        }
                        onSuppliersChanged={() => setSuppliersRefreshKey((prev) => prev + 1)}
                        onSessionExpired={handleSessionExpired}
                      />
                    </div>
                  )}
                </>
              )}
            </section>
          )}
        </div>
      </main>
    </div>
  );
}
