# BizPilot — Portfolio & Career Material

Positioning guide, resume copy, pitch scripts, and architectural trade-off talking points for fresher Java backend / full-stack developer applications. Every statement below reflects actual implemented code and verified behavior on [https://bizpilot-73r5.onrender.com](https://bizpilot-73r5.onrender.com).

---

## 1. One-Line Project Description

Multi-tenant retail operations workspace and grounded AI assistant built with Java 21, Spring Boot 3.5, PostgreSQL/Flyway, React 19, and Google Gemini.

---

## 2. Short Project Summary

BizPilot is a full-stack business operations application designed for small Indian retail shops to manage inventory, supplier links, counter and credit sales, partial customer repayments, daily overviews, and bilingual natural-language reporting (`English` and Roman-script `Hinglish`). Instead of letting an LLM query the database or generate financial figures directly, BizPilot restricts Google Gemini strictly to structured intent and language classification, while Spring Boot computes every balance, stock quantity, and sales total transactionally in Java against PostgreSQL. The application also exposes a stateless, read-only public demo workspace (`/demo` — *Patel Stores*) isolated from authenticated workspaces, sessions, PostgreSQL tables, and live AI quotas.

---

## 3. Four ATS-Friendly Resume Bullet Points

- **Engineered a multi-tenant retail & credit-ledger backend** using **Java 21, Spring Boot 3.5.16, Spring Data JPA, and PostgreSQL 16 (Flyway V1–V7)** supporting ACID inventory adjustments, counter/credit checkouts, partial repayments, and dashboard aggregations scoped by workspace ownership.
- **Prevented concurrent overselling and duplicate charges** by implementing consistent UUID-ordered `PESSIMISTIC_WRITE` (`SELECT ... FOR UPDATE`) locking, `NUMERIC(12, 2)` decimal arithmetic, partial/deferred database constraints, and per-workspace request-ID idempotency keys verified across 58 automated tests.
- **Built a hallucination-free AI assistant (`Ask BizPilot`)** integrating `gemini-3.5-flash-lite` solely for strict JSON schema intent and language (`English` / `Hinglish`) classification, backed by prompt-injection safeguards, offline deterministic quick-question fallbacks, and an atomic PostgreSQL daily quota gate (`gemini_daily_usage`).
- **Hardened and deployed a single-origin containerized preview (`React 19 + Vite` bundled in Spring Boot) on 512 MB RAM / 0.1 CPU (Render Free + Neon PostgreSQL)** using AppCDS, `BCrypt(12)` concurrency semaphores, proxy-independent rate limiting, CSP/CSRF headers, and a stateless read-only `/demo` experience consuming `~287–307 MiB` RAM.

---

## 4. GitHub Repository Description

Full-stack retail inventory, credit-ledger, and grounded AI assistant (`Java 21`, `Spring Boot 3.5`, `PostgreSQL`/`Flyway`, `React 19`, `TypeScript`) with pessimistic concurrency control, proxy-independent rate limiting, Gemini intent routing, and a stateless live demo.

*(Suggested GitHub Topics: `java-21`, `spring-boot`, `postgresql`, `flyway`, `react`, `typescript`, `spring-security`, `gemini-api`, `docker`, `concurrency`)*

---

## 5. LinkedIn Project Description

**BizPilot — Retail Operations Workspace & Grounded AI Copilot**
Live Preview: https://bizpilot-73r5.onrender.com | Interactive Demo (No Sign-Up): https://bizpilot-73r5.onrender.com/demo

Built a full-stack operations workspace tailored for small retail shops managing daily cash/UPI sales, credit balances, supplier links, and stock reorders.

**Highlights:**
- **Concurrency & Financial Integrity:** Consistent UUID-ordered pessimistic row locks (`FOR UPDATE`) in PostgreSQL prevent negative stock and double-spending under simultaneous buyers or parallel partial repayments, paired with idempotent request IDs and exact `BigDecimal` / `NUMERIC(12, 2)` arithmetic.
- **Grounded AI Without Hallucinations:** Google Gemini (`gemini-3.5-flash-lite`) acts purely as a read-only intent and language (`English` / Roman `Hinglish`) classifier constrained to a fixed operation enum. All numbers, overdue calculations (`Asia/Kolkata` business clock), and deep links come deterministically from transactional SQL/Java services.
- **Production Hardening on Free-Tier Constraints:** Packaged React 19 static assets inside a layered Spring Boot 3.5.16 Docker image with AppCDS (`512 MB RAM / 0.1 CPU`), session-fixation rotation, cookie-based SPA CSRF protection, bounded auth semaphores protecting BCrypt CPU usage, a PostgreSQL-persisted daily Gemini quota, and an isolated stateless `/demo` mode.

---

## 6. 60-Second Interview Introduction

> "BizPilot is a full-stack retail operations and ledger platform I built using Java 21, Spring Boot 3.5, PostgreSQL with Flyway, and React 19 with TypeScript. Small shop owners typically track stock, customer credit, and daily collections across paper notebooks, which makes concurrent updates and overdue follow-ups error-prone.
>
> In BizPilot, every product update, stock movement, credit checkout, and later repayment runs inside a database transaction using exact `BigDecimal` math, pessimistic row locks ordered consistently by product UUID to prevent deadlocks, and request-ID idempotency so network retries never charge or deduct stock twice.
>
> I also added *Ask BizPilot*, a bilingual English and Roman-script Hinglish assistant powered by Google Gemini. To eliminate math hallucinations and data leaks, Gemini never sees the database—it only returns a strict JSON intent enum and language, and Spring Boot computes every number deterministically. Finally, I hardened the app with Spring Security, deployed it with Docker and AppCDS onto a 512 MB container on Render backed by Neon PostgreSQL, and built a stateless read-only `/demo` mode so recruiters can test every workflow safely without signing up."

---

## 7. Three-Minute Technical Project Explanation

1. **Problem & Domain Model (30s):**
   Local shopkeepers need unified tracking across stock ledger movements, supplier links, walk-in cash sales, credit sales (`due_date`, partial checkout payments, and later installments), and overdue monitoring in Indian Standard Time (`Asia/Kolkata`). Splitting business state across Flyway migrations V1 through V7 enforces invariants directly in PostgreSQL (`CHECK` constraints, partial indexes on open balances, and composite deferrable workspace foreign keys so one workspace can never link to another workspace's supplier, customer, or sale).
2. **Backend Architecture & Concurrency (60s):**
   Clean layered Spring Boot architecture: controllers (`@Validated`, Jakarta Bean Validation), service layer with `TransactionTemplate` / `@Transactional` boundaries, and Spring Data JPA repositories with custom JPQL queries. During multi-item checkout (`SaleService`), duplicate SKUs in a cart are merged first, product UUIDs are sorted deterministically, and rows are locked with `LockModeType.PESSIMISTIC_WRITE` (`SELECT ... FOR UPDATE`). If prices changed since cart review, `SalePriceChangedException` returns revised totals; if any line lacks stock, the whole transaction rolls back. Every sale and later payment requires a client-generated `requestId` backed by a unique `(workspace_id, request_id)` database constraint to make retries idempotent.
3. **Grounded AI Assistant (45s):**
   *Ask BizPilot* accepts free-text questions in English or Hinglish. Before invoking Gemini (`HttpGeminiQuestionClassifier`), `AssistantService` verifies workspace ownership and enforces per-user minute/day limits plus a global per-minute limit and a PostgreSQL-backed daily budget (`PersistentGeminiBudgetService` using an atomic `INSERT ... ON CONFLICT DO UPDATE ... WHERE request_count < ? RETURNING request_count` reset at `America/Los_Angeles` midnight). Gemini strictly maps the prompt into one of five read-only operations plus `UNSUPPORTED` using `responseSchema`. Even if `GEMINI_API_KEY` is removed or quota is exhausted, the five deterministic quick-question buttons keep working through Java services alone.
4. **Security, Performance & Recruiter Demo (45s):**
   Because Render Free sits behind an unverified shared proxy IP tier, trusting raw `X-Forwarded-For` headers could let attackers spoof IPs or allow one noisy neighbor to lock out everyone. So auth defaults to `PROXY_INDEPENDENT` mode: failed login limits combine normalized account keys, global minute caps, and a bounded `Semaphore(2)` before BCrypt strength 12 to protect the 0.1 CPU. For static SPA hosting inside one container, `Dockerfile` bundles Vite's output into Spring Boot static assets and builds an 85 MB AppCDS archive, keeping runtime container RSS under `~307 MiB`. Finally, `/api/demo/**` runs on a dedicated stateless Spring Security filter chain (`SessionCreationPolicy.STATELESS`, `GET`/`HEAD` only) backed by an `AtomicReference` snapshot cached per IST date—guaranteeing zero sessions, zero DB rows, and zero Gemini calls from anonymous visitors.

---

## 8. Major Technical Challenges & Actual Solutions

| Challenge | Evidence / Constraint | Implemented Solution |
| --- | --- | --- |
| **Concurrent buyers racing for the last item & deadlocks on opposite cart orderings** | Buyer A buys `[Prod 1, Prod 2]`; Buyer B buys `[Prod 2, Prod 1]` when stock is `1`. | `SaleService.executeConfirmInTransaction` merges duplicate cart lines, sorts distinct product UUIDs lexicographically, and acquires `LockModeType.PESSIMISTIC_WRITE` in consistent order before validating prices and deducting stock. |
| **Double submissions / dropped HTTP responses on slow connections** | Mobile counter users retrying checkout or partial payments on flaky connections. | Unique `(workspace_id, request_id)` constraints on both `sales` and `sale_payments`; `SaleService` catches `DataIntegrityViolationException`, verifies payload equality against the stored record, and returns the original receipt (rejecting conflicting payloads with `409 Conflict`). |
| **Unverified reverse-proxy IP headers on free cloud hosting** | Trusting raw `X-Forwarded-For` enables spoofing; collapsing everyone behind a shared proxy blocks unrelated visitors. | Implemented `RATE_LIMIT_CLIENT_IP_MODE=PROXY_INDEPENDENT` as default in `ClientIpResolver` & `AuthService`, using account-scoped limits + global budgets instead of untrusted headers, while retaining `VERIFIED_IP` for explicit trusted CIDRs. |
| **BCrypt CPU starvation & JVM memory limits (`512 MB RAM / 0.1 CPU`)** | `BCrypt(12)` spikes a single 0.1 vCPU thread; large JVM heaps OOM-kill containers on free tiers. | Bounded in-flight auth (`Semaphore` max 2 concurrent, queue 8, 3s timeout) before `AuthenticationManager.authenticate`, `RequestSizeLimitFilter` capping bodies at 64 KB (including chunked streams), Hikari pool `max=4`, `-XX:+UseSerialGC`, `-XX:MaxRAMPercentage=45.0`, and AppCDS (`application.jsa`). |
| **First-request TLS handshake timeouts to Gemini API on throttled CPU** | Cold JCA/SSL provider initialization under 0.1 CPU exceeded request budgets on the first call. | Added `HttpGeminiQuestionClassifier.warmTlsProvidersAsync()` triggered asynchronously on `ApplicationReadyEvent` + forced `HttpClient.Version.HTTP_1_1`. |
| **Stale overview totals & chart double-counting** | Joining multi-line `sale_lines` with multi-row `sale_payments` inflates SQL `SUM()` aggregates. | `OverviewService` aggregates sales, `AT_SALE` / `LATER_PAYMENT` collections, open balances (`balance_due > 0`), and recent activity independently at each table's natural grain, assisted by V6 partial/covering indexes. |

---

## 9. Key Architectural Decisions & Trade-Offs

| Decision | Alternative Considered | Why BizPilot Chose This & Trade-Off Accepted |
| --- | --- | --- |
| **Gemini as structured intent classifier only** | Text-to-SQL or RAG feeding customer rows to LLM | Zero financial hallucination risk, deterministic `BigDecimal` reports, minimal token cost, no customer PII or DB schemas sent to external AI. *Trade-off:* Users are limited to the five supported analytical intents rather than open-ended ad-hoc queries. |
| **PostgreSQL-backed `gemini_daily_usage` budget (`REQUIRES_NEW`)** | Pure in-memory counter or Redis | Survives container restarts and Render idle spin-downs without adding Redis infrastructure cost. *Trade-off:* Adds one lightweight primary-key upsert per free-text AI call; relies on `America/Los_Angeles` clock matching Google's RPD reset window. |
| **In-memory `ConcurrentHashMap` rate limiter** | Redis distributed bucket | Zero extra infra cost/memory inside a 512 MB footprint; uses bounded capacity (`maxEntries=10000`) and atomic multi-rule rollback (`tryConsumeGroup`). *Trade-off:* Auth/assistant rate limits reset on container restarts and suit single-instance deployment only. |
| **Stateless in-memory `/demo` service with `AtomicReference<DemoSnapshot>`** | Shared writable demo workspace in Postgres or per-visitor temp DB rows | Zero anonymous DB bloat, zero session allocations, instant O(1) reads after first request per IST date, guaranteed read-only isolation. *Trade-off:* Visitors cannot persist custom mutations in `/demo` (registration is required to save records). |
| **Session cookies (`HttpSession` + `CookieCsrfTokenRepository`) inside single-origin container** | Stateless JWT in `localStorage` across separate Vercel + Render origins | Eliminates third-party cookie restrictions, keeps session tokens `HttpOnly`, rotates session IDs against fixation, and simplifies CORS. *Trade-off:* Stateful `JSESSIONID`/`BIZPILOT_SESSION` is tied to the single JVM instance until sticky/external sessions are added. |
