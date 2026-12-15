# BizPilot — AI-Powered Business Operations Copilot

Multi-tenant retail inventory, credit-ledger, supplier, and grounded AI assistant built with **Java 21**, **Spring Boot 3.5.16**, **PostgreSQL 16 (Flyway V1–V7)**, **React 19 + TypeScript + Vite 8**, and **Google Gemini** (`gemini-3.5-flash-lite`).

- **Live Hosted Preview:** https://bizpilot-73r5.onrender.com
- **Interactive Recruiter Demo (No Sign-Up Required):** https://bizpilot-73r5.onrender.com/demo
- **Technical Architecture & Mermaid Diagrams:** [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)
- **Resume, Pitch & Trade-Offs:** [docs/PORTFOLIO.md](docs/PORTFOLIO.md)
- **Project-Specific Interview Guide (40 Q&As):** [docs/INTERVIEW.md](docs/INTERVIEW.md)

---

## Business Problem Statement

Small Indian retail and stationery shops often manage stock levels, supplier reorders, walk-in sales, and customer credit (*udhaar*) across separate paper registers or basic spreadsheets. That fragmentation causes three everyday operational failures:

1. **Stock drift & overselling:** Updating item prices or selling items concurrently without ledger movements leads to negative stock or silent mismatches.
2. **Untracked credit balances:** Partial payments collected weeks after a bill rarely link back to the original itemized invoice or distinguish *due today* from *overdue* in Indian Standard Time (`Asia/Kolkata`).
3. **Unsafe AI adoption risk:** Connecting a generative AI model directly to SQL or financial totals risks arithmetic hallucinations and leaking customer data outside the tenant boundary.

## Proposed Solution

BizPilot replaces fragmented shop registers with one transactional workspace scoped to each signed-in shop owner:

- **ACID Inventory & Sale Ledger:** Separate metadata edits from stock movements (`OPENING_STOCK`, `ADJUSTMENT`, `SALE`) protected by consistent UUID-ordered `PESSIMISTIC_WRITE` row locks (`SELECT ... FOR UPDATE`), request-ID idempotency, and `NUMERIC(12, 2)` / `BigDecimal` math.
- **Credit Receipts & Installment Tracking:** Captures historical line-item price snapshots (`sale_lines`), splits checkout payments (`AT_SALE`) from later collections (`LATER_PAYMENT`), and prevents overpayment via receipt-level pessimistic row locks.
- **Hallucination-Free Bilingual AI (`Ask BizPilot`):** Uses Google Gemini solely as a structured JSON intent and language (`English` or Roman-script `Hinglish`) router across five read-only operations—never exposing customer rows to Gemini—while computing all INR totals, dates, and record links deterministically in Java + PostgreSQL.
- **Zero-Friction Recruiter Demo (`/demo`):** Lets first-time visitors explore a mathematically consistent *Patel Stores* workspace without authentication, HTTP sessions, PostgreSQL mutations, or Gemini quota consumption.

---

## Key Features & Screenshots

### Landing Experience & Interactive Preview
![BizPilot Landing Page](docs/screenshots/landing-page.png)

### Live Recruiter Demo Overview (`Patel Stores`)
Time-scoped daily metrics (`Sales today` and `Payments received today` vs `Current` open balances), low-stock alerts, overdue receipts ordered oldest-first, and unified 10-item `Recent activity` stream.

| Desktop Overview (`1440×900`) | Mobile Demo (`390×844`) |
| --- | --- |
| ![Patel Stores Overview](docs/screenshots/demo-overview.png) | ![Mobile Demo Overview](docs/screenshots/mobile-demo.png) |

### Inventory, Stock Movements & Supplier Links
Track trimmed case-insensitive SKUs, configurable thresholds (`In stock`, `Low stock`, `Out of stock`), full signed movement history, and preferred supplier filtering (`Shree Stationery Distributors`, unassigned items, search by name/SKU).

| Inventory & Movement History | Suppliers Directory & Linked Products |
| --- | --- |
| ![Inventory Management](docs/screenshots/inventory-management.png) | ![Supplier Management](docs/screenshots/supplier-management.png) |

### Counter Sales, Historical Receipts & Credit Ledger
Supports walk-in paid checkouts and credit checkouts requiring a linked customer, price-change confirmation guards, historical receipt snapshots, and per-receipt installment recording.

| Itemized Receipt (`SALE-1045`) | Customer Balances & Open Receipts |
| --- | --- |
| ![Sales Receipt](docs/screenshots/sales-receipt.png) | ![Customer Outstanding Balances](docs/screenshots/customer-balances.png) |

### Ask BizPilot (`Simulated Demo` vs `Live Gemini AI`)
> **Important distinction:** In public `/demo` mode (shown below), **Ask BizPilot** carries a `SIMULATED DEMO` badge—the five quick-question buttons execute deterministic `GET /api/demo/assistant` queries against *Patel Stores*, predefined examples route locally without calling Gemini, and unrecognized free-text queries explain that **live Gemini AI** is unlocked only after signing in to an authenticated workspace.

![Ask BizPilot Simulated Demo Report](docs/screenshots/ask-bizpilot.png)

In an **authenticated workspace**, when `GEMINI_API_KEY` is configured on the server:
- Quick-question pills still run deterministically without invoking Gemini (`30/min` per user).
- Free-text English and Hinglish questions (`"Aaj kitni bikri hui aur kitna paisa mila?"`, `"Kiska paisa baaki hai?"`, etc.) route through Google Gemini (`gemini-3.5-flash-lite`) within configured per-user and global persistent budgets, returning typed Java/SQL numbers and deep links.

---

## Technology Stack

| Layer | Technologies Used |
| --- | --- |
| **Backend** | Java 21, Spring Boot `3.5.16`, Spring Web, Spring Security, Spring Data JPA (Hibernate `6.6.x`), Jakarta Bean Validation, Tomcat `10.1.63` |
| **Database & Migrations** | PostgreSQL `16`, Flyway (`V1`–`V7`), HikariCP (`max-pool-size: 4`, `min-idle: 1`) |
| **AI Routing** | Google Gemini Developer API (`v1beta`, `gemini-3.5-flash-lite`) via Java 21 `HttpClient` (`HTTP/1.1`) |
| **Frontend** | React `19.3.1`, TypeScript, Vite `8.4.1`, self-hosted `@fontsource-variable/dm-sans` |
| **Container & Hosting** | Multi-stage `Dockerfile` (`node:22-alpine` → `maven:3.9.9-temurin-21` → `eclipse-temurin:21-jre-alpine` + AppCDS), Render Free (`512 MB RAM / 0.1 CPU`), Neon Free PostgreSQL (TLS) |

---

## System Architecture

BizPilot is packaged as a **single-origin modular monolith** where Spring Boot serves both the compiled Vite frontend bundle (`classpath:/static/`) and `/api/**` endpoints. Domain packages (`auth`, `workspace`, `inventory`, `sales`, `customers`, `suppliers`, `overview`, `assistant`, `demo`) isolate API controllers, transactional service logic, JPA repositories, and strict workspace ownership enforcement.

See **[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)** for all 11 Mermaid diagrams covering layering, transactions, concurrency locks, session lifecycle, rate limiting, and deployment.

---

## AI Assistant Architecture

1. **Workspace Authorization First:** `AssistantService.ask` verifies workspace ownership (`requireOwnedWorkspace`) before consuming quotas or calling Gemini.
2. **Closed-Schema Classification:** `HttpGeminiQuestionClassifier` sends only the fixed `SYSTEM_PROMPT` and the untrusted user string to Gemini with `responseMimeType: "application/json"` and `responseSchema` locking `operation` to five read-only operations (`TODAY_SALES_AND_COLLECTIONS`, `REORDER_STOCK_REVIEW`, `OVERDUE_CUSTOMERS`, `OUTSTANDING_CUSTOMERS`, `TOP_SELLING_PRODUCTS`) or `UNSUPPORTED`, plus language (`ENGLISH` | `HINGLISH`).
3. **Zero PII Exposure & Prompt-Injection Defense:** No customer records, totals, SKUs, or credentials are sent to Gemini; prompt-injection attempts map to `UNSUPPORTED`.
4. **Deterministic Execution:** Java runs read-only transactions (`setRollbackOnly()`) using `OverviewService`, `InventoryService` stock/thresholds, 7-day `Asia/Kolkata` calendar windows, and exact `BigDecimal` math.
5. **Quota & Reliability Controls:** Enforces per-user (`5/min`, `50/day`) and global per-minute (`10 RPM`) memory limits plus an atomic PostgreSQL daily counter (`PersistentGeminiBudgetService`, `400 RPD`, `America/Los_Angeles` midnight reset) with async `ApplicationReadyEvent` TLS provider warmup and zero automatic retry storms.

---

## Database Architecture

Flyway manages seven sequential, forward-only migrations (`backend/src/main/resources/db/migration/`):
- **V1:** `users`, `workspaces` (one workspace per owner via `uq_workspaces_owner`)
- **V2:** `products` (functional unique index `uq_products_workspace_sku_ci` on `(workspace_id, LOWER(TRIM(sku)))`, non-negative `CHECK` constraints), `stock_movements`
- **V3:** `sales`, `sale_lines` (price/name/SKU snapshot), `sale_reference_seq`, `SALE` link in `stock_movements`
- **V4:** `customers`, credit checkout columns (`customer_id`, `due_date`, `initial_paid_amount`, `balance_due` with `chk_sales_credit_requires_customer`), `sale_payments` (`AT_SALE` / `LATER_PAYMENT`), V3 backfill, deferrable workspace FKs
- **V5:** `suppliers`, `preferred_supplier_id` on `products` with composite deferrable workspace FK
- **V6:** Covering activity indexes + partial open-balance index `idx_sales_workspace_open_balance (workspace_id, due_date) WHERE balance_due > 0`
- **V7:** `gemini_daily_usage` persistent daily request budget table

---

## Security Implementation

- **Authentication & Sessions:** `BCryptPasswordEncoder(12)` guarded by a bounded `Semaphore(2)` before `AuthenticationManager`, session fixation protection (`httpRequest.changeSessionId()`), and `BIZPILOT_SESSION` (`HttpOnly`, `SameSite=Lax`, `Secure` behind HTTPS via `COOKIE_SECURE=true` and `FORWARD_HEADERS_STRATEGY=framework`).
- **CSRF & Browser Headers:** `CookieCsrfTokenRepository.withHttpOnlyFalse()` with `SpaCsrfTokenRequestHandler`, strict `Content-Security-Policy` (`default-src 'self'`, `object-src 'none'`, `frame-ancestors 'none'`), `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy`, `Permissions-Policy`, and `HSTS`.
- **Proxy-Independent Rate Limiting:** Defaults `RATE_LIMIT_CLIENT_IP_MODE` to `PROXY_INDEPENDENT` so untrusted `X-Forwarded-For` headers or shared PaaS proxy IPs cannot be abused to spoof limits or lock out unrelated users (supports `VERIFIED_IP` when trusted proxy CIDRs are configured).
- **Payload & Input Bounds:** Tomcat 64 KB limits reinforced by `RequestSizeLimitFilter` (guards chunked requests without `Content-Length`), Bean Validation (`@Size`, `@Digits`, `@DecimalMin`), `@NoControlChars`, and production stack-trace suppression (`server.error.include-message: never`).

---

## Public Demo Isolation (`/demo`)

- Routed through a dedicated `@Order(1)` Spring Security filter chain (`securityMatcher("/api/demo/**")`) configured with `SessionCreationPolicy.STATELESS`, `NullSecurityContextRepository`, `NullRequestCache`, and disabled CSRF.
- Permits only `HttpMethod.GET` and `HttpMethod.HEAD`; rejects `POST`/`PUT`/`PATCH`/`DELETE` with `403 FORBIDDEN`.
- `DemoController` delegates exclusively to `DemoWorkspaceService` (zero JPA repositories, zero database connections, zero `GeminiQuestionClassifier`).
- Caches a single immutable `DemoSnapshot` (`List.copyOf` / `Map.copyOf`) per `Asia/Kolkata` date inside an `AtomicReference`, automatically rolling over at IST midnight relative to the injected `Clock`.
- Anonymous `/api/workspaces/{id}/**` queries return `401`; authenticated requests targeting demo UUID `00000000-0000-0000-0000-00000000de10` return `404`.

---

## Local Installation Prerequisites

- **Java 21** (JDK 21)
- **Apache Maven 3.9+**
- **Node.js 20+** and **npm**
- **Docker** and **Docker Compose** (PostgreSQL `16`)

---

## Quick Start (Local Development)

1. **Create `.env` from the template** (replace `change-me-local-password`; never commit `.env`):
   ```bash
   cp .env.example .env
   ```
2. **Start PostgreSQL 16:**
   ```bash
   docker compose up -d
   ```
   Wait until `docker compose ps` reports `healthy`. Flyway applies `V1`–`V7` automatically on backend startup.
3. **Start Spring Boot backend** (note: Spring Boot does not load `.env` automatically):
   ```bash
   set -a && source .env && set +a
   mvn -f backend/pom.xml spring-boot:run
   ```
4. **Start React frontend (Vite dev server):**
   ```bash
   npm install
   npm run dev
   ```
5. **Open in browser:**
   - Landing page: <http://localhost:5173/>
   - Interactive Demo (*Patel Stores*): <http://localhost:5173/demo>
   - Workspace Auth / App: <http://localhost:5173/workspace>
6. **Stop cleanly while preserving PostgreSQL data (`bizpilot_pgdata` volume):**
   ```bash
   docker compose stop
   ```
   *(Avoid `docker compose down -v`, which removes the persistent volume.)*

---

## Environment Variable Reference

| Variable | Default (`application.yml` / `.env.example`) | Purpose |
| --- | --- | --- |
| `POSTGRES_DB` / `POSTGRES_USER` / `POSTGRES_PASSWORD` | `bizpilot` / `bizpilot` / *required* | Local Docker PostgreSQL container bootstrap (`compose.yaml`) |
| `POSTGRES_PORT` | `5432` | Host PostgreSQL port mapping |
| `DB_URL` | *required* | JDBC URL (use TLS `?sslmode=require` on hosted DBs) |
| `DB_USERNAME` / `DB_PASSWORD` | *required* | Database credentials |
| `SERVER_PORT` | `8080` | Spring Boot HTTP port |
| `HIKARI_MAX_POOL_SIZE` / `HIKARI_MIN_IDLE` | `4` / `1` | HikariCP connection pool sizing |
| `COOKIE_SECURE` | `false` (`true` on HTTPS) | Marks `BIZPILOT_SESSION` cookie `Secure` |
| `SESSION_TIMEOUT` | `30m` | Inactive HTTP session expiration |
| `FORWARD_HEADERS_STRATEGY` | `framework` | Honors proxy scheme/host headers for `XSRF-TOKEN` `Secure` flag |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:5173,http://127.0.0.1:4173` | Comma-separated allowed CORS origins |
| `MAX_REQUEST_BODY_BYTES` | `65536` | Max JSON request payload enforced by `RequestSizeLimitFilter` |
| `RATE_LIMIT_CLIENT_IP_MODE` | `PROXY_INDEPENDENT` | `PROXY_INDEPENDENT` (safe default behind Render) or `VERIFIED_IP` |
| `RATE_LIMIT_TRUSTED_PROXIES` | *(empty)* | Explicit trusted proxy CIDRs (used only when `VERIFIED_IP`) |
| `GEMINI_API_KEY` | *(empty / optional)* | Google Gemini Developer API key for authenticated free-text Ask BizPilot |
| `GEMINI_MODEL` | `gemini-3.5-flash-lite` | Gemini model ID override |
| `GEMINI_REQUEST_TIMEOUT` | `25s` | HTTP client request timeout per classification call |
| `GEMINI_GLOBAL_PER_MINUTE_BUDGET` | `10` | Global Gemini RPM ceiling |
| `GEMINI_GLOBAL_DAILY_BUDGET` | `400` | Global persistent Gemini RPD ceiling (`America/Los_Angeles` reset) |
| `VITE_API_PROXY_TARGET` | `http://localhost:8080` | Vite dev/preview proxy target |

---

## Docker Setup Instructions

Build the production single-origin image (builds Vite assets, extracts Spring Boot layers, generates the build-time AppCDS archive):

```bash
docker build -t bizpilot-preview:latest .
```

Run against an external PostgreSQL 16 database (`512 MB` compatible flags are already in `Dockerfile` `ENTRYPOINT`):

```bash
docker run -d --name bizpilot-app \
  -p 8080:8080 \
  --memory=512m \
  -e JAVA_TOOL_OPTIONS="-Xms64m -Xmx256m" \
  -e DB_URL="jdbc:postgresql://<db-host>:5432/<db-name>?sslmode=require" \
  -e DB_USERNAME="<db-user>" \
  -e DB_PASSWORD="<db-password>" \
  -e COOKIE_SECURE="true" \
  -e FORWARD_HEADERS_STRATEGY="framework" \
  -e CORS_ALLOWED_ORIGINS="https://<your-domain>" \
  bizpilot-preview:latest
```

---

## Testing Instructions

Ensure local PostgreSQL is running (`docker compose up -d`) and `.env` is loaded before running Maven integration tests (real PostgreSQL 16 is used across all integration tests; no H2 substitutes):

```bash
# 1. Frontend TypeScript check & production bundle
npm run build

# 2. Full backend unit & integration suite (58 tests)
set -a && source .env && set +a
mvn -f backend/pom.xml test
```

Test coverage spans `InventoryIntegrationTest`, `SalesIntegrationTest`, `CreditSalesIntegrationTest`, `OverviewIntegrationTest`, `SupplierIntegrationTest`, `AssistantIntegrationTest`, `HttpGeminiQuestionClassifierTest`, `RateLimiterAndProxyUnitTest`, `SecurityHardeningIntegrationTest`, `ProxyIndependentSecurityIntegrationTest`, `Phase2SafetyIntegrationTest`, and `DemoWorkspaceIntegrationTest`.

---

## Deployment Architecture (Render Free + Neon Free)

- **Compute:** Render Free Docker Web Service in Singapore (`512 MB RAM`, `0.1` shared vCPU, `/api/health` readiness check).
- **Database:** Neon Free PostgreSQL 16 in Singapore over TLS (`sslmode=require`, Flyway `V1–V7` applied at boot).
- **AI Provider:** Google Gemini Developer API free tier (`gemini-3.5-flash-lite`, confirmed account ceiling `15 RPM / 250,000 TPM / 500 RPD`, guarded by app ceilings `10 RPM / 400 RPD`).

---

## Verified Performance & Resource Measurements

*(Measurements from commit `1c68852` verification runs—reported separately for local constrained Docker vs live Render Free.)*

- **Test & Build Status:** `npm run build` (`331 ms`), `mvn test` (**58 / 58 PASS**, `0` failures, `0` skipped).
- **Local Constrained Docker (`--memory=512m --cpus=0.1`, `-Xms64m -Xmx256m`, `85 MB` AppCDS, fresh PostgreSQL 16):**
  - Full Spring Boot startup (incl. Flyway V1–V7 in `1.996 s`): **193.197 s** (process `201.897 s`)
  - Container RAM usage: **287.5 MiB / 512 MiB** (`56.16%`) idle → **306.8 MiB / 512 MiB** (`59.91%`) post-burst
  - Warm cached `GET /api/demo/overview`: **182.8 ms** (down from `~585 ms` uncached under `0.1 CPU`)
  - Bounded 8-thread concurrent `/api/demo/**` read burst: **8/8 `HTTP 200`** in `3.72 s`, `0` DB rows written
- **Live Render Production Warm Latency (`https://bizpilot-73r5.onrender.com`):**
  - `/api/health`: **222.3 ms** | `/api/demo/workspace`: **225.2 ms** | `/api/demo/overview`: **461.6 ms** | `/demo`: **470.2 ms** | `/api/demo/products`: **790.8 ms**
  - Authenticated QA `POST /api/auth/login` (`BCrypt(12)` on 0.1 CPU): **10,271.7 ms**
  - Authenticated QA deterministic quick questions (`5/5`): **357.0 ms – 1,187.8 ms**
  - Controlled live Gemini query (`"Kiska paisa abhi baaki hai?"`): **4,515.4 ms** (`OUTSTANDING_CUSTOMERS`, `HINGLISH`, `100%` figure parity with deterministic answer)
- **Container Security Scan (`Trivy` on `bizpilot-preview:v5.2`):** Alpine `3.24.4` OS packages reported **0** HIGH/CRITICAL vulnerabilities.

---

## Known Limitations

1. **Free-tier cold starts & slow BCrypt on `0.1 CPU`:** Render Free spins down inactive services after idle periods; cold JVM startup takes ~2–3+ minutes, and `BCrypt(12)` login checks take ~4.6–10.3s under 0.1 vCPU throttling.
2. **Shared single-instance state:** `InMemoryRateLimiter` and `HttpSession` are stored in memory inside the single container, so rate-limit windows and login sessions reset on container restarts or redeploys (unlike `gemini_daily_usage`, which persists in PostgreSQL).
3. **Shared Gemini Free-tier quotas & data terms:** Free-text **Ask BizPilot** shares global project ceilings (`15 RPM / 500 RPD` provider cap; `10 RPM / 400 RPD` app budget) across all authenticated workspaces. Google Gemini API free-tier usage is subject to Google's free-tier data-processing terms; users are warned not to enter confidential secrets or PII in free-text prompts.
4. **Public demo capacity & read-only scope:** `/demo` caches 1 snapshot per IST date in memory and enforces strict `GET`/`HEAD`-only routes (`403` on mutations); heavy automated abuse at the container edge is constrained by Render Free's single 0.1 vCPU capacity.
5. **Upstream `spring-webmvc` `6.2.19` advisories (`CVE-2026-47884`, `CVE-2026-47890`):** Trivy flags two Critical Spring advisories fixed only in Spring Framework `7.0.9` (major Spring Boot 4 upgrade); both `XsltView` RCE and SSE view corruption are non-reachable in BizPilot (JSON REST + static SPA only).

---

## Future Scope

- Multi-user role-based access control (owner vs cashier/staff permissions per workspace).
- Shared/external session & distributed rate-limit store (`Redis` / JDBC session) when scaling beyond a single Render container.
- Purchase order creation & WhatsApp/PDF receipt sharing tied to existing suppliers and customers.
- Barcode/camera scanner lookup and CSV catalog import/export.
- Upgrading to Spring Boot 4 / Spring Framework 7 once ecosystem GA migration is scheduled.
