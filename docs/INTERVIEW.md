# BizPilot — Project-Specific Technical Interview Preparation (40 Q&As)

Every answer below maps directly to classes, migrations, and runtime configuration implemented in **BizPilot** (commit `1c68852`). Each question includes a realistic **Follow-up** a senior Java interviewer is likely to ask.

---

## Core Java

### 1. Why did you use Java 21 `record` classes for DTOs instead of standard POJOs with getters/setters?
**Answer:** All request/response contracts across BizPilot (`InventoryDtos`, `SaleDtos`, `CustomerDtos`, `SupplierDtos`, `OverviewDtos`, `AssistantDtos`, `WorkspaceDtos`, and `DemoWorkspaceService` internal seeds/snapshots) are modeled as Java `record`s. Records give shallow immutability, canonical constructors, concise equals/hashCode/toString for test assertions and snapshot comparison, and zero boilerplate. Because DTOs never double as JPA entities, mutability is isolated inside Hibernate-managed entity classes (`ProductEntity`, `SaleEntity`, etc.).
- **Follow-up:** *What happens if you deserialize JSON into a `record` missing a field?*
  Jackson's parameter-names module (bundled with Spring Boot) maps primitives to defaults (`0`/`false`) and objects to `null`; Jakarta Bean Validation (`@NotNull`, `@NotBlank`, `@Size`) on record components catches missing/invalid fields before the service runs, producing structured `400 Bad Request` field errors via `GlobalExceptionHandler`.

### 2. Why is `BigDecimal` mandatory for money in BizPilot instead of `double`, and how do you handle scale/rounding?
**Answer:** Binary floating-point types (`float`/`double`) cannot represent base-10 paisa accurately (e.g., `0.1 + 0.2`), causing drift across multi-line receipts, split partial payments, and overview aggregates. Every price, line total, payment, and balance in BizPilot uses `BigDecimal` mapped to PostgreSQL `NUMERIC(12, 2)`. In `SaleService`, unit prices normalize with `setScale(2, RoundingMode.HALF_UP)`, while additions, subtractions, and integer-quantity multiplications assert `setScale(2, RoundingMode.UNNECESSARY)` so silent precision loss would fail immediately.
- **Follow-up:** *Why use `compareTo` instead of `equals` on `BigDecimal`?*
  `BigDecimal.equals` checks both value and scale (`new BigDecimal("200.0").equals(new BigDecimal("200.00"))` is `false`), whereas `compareTo(...) == 0` checks numeric equality (used in `SaleService` when verifying `expectedUnitPrice` or `initialPaid <= grandTotal`).

### 3. Why did you inject `java.time.Clock` across services (`SaleService`, `CustomerService`, `OverviewService`, `AssistantService`, `PersistentGeminiBudgetService`, `DemoWorkspaceService`)?
**Answer:** Calling `Instant.now()` or `LocalDate.now()` statically couples business logic to the JVM's host clock and timezone (UTC in Render Docker containers). Injecting a Spring `Clock` bean lets BizPilot derive `Asia/Kolkata` business dates (`BusinessDateUtils.today(clock)`) for overdue detection and 7-day sales windows, `America/Los_Angeles` dates (`PersistentGeminiBudgetService.QUOTA_RESET_ZONE`) for Gemini RPD resets, and deterministic time-travel tests in `OverviewIntegrationTest`, `AssistantIntegrationTest`, and `DemoWorkspaceIntegrationTest` without flaky `Thread.sleep`.
- **Follow-up:** *What happens to cached `/demo` snapshots at IST midnight?*
  `DemoWorkspaceService.getSnapshot()` compares `BusinessDateUtils.today(clock)` with `existing.businessDate()` on every read and atomically swaps in a fresh immutable `DemoSnapshot` via `AtomicReference.compareAndSet` upon date rollover.

---

## Object-Oriented Design (OOP)

### 4. Why are your domain entities (`ProductEntity`, `SaleEntity`) mutable classes with protected no-arg constructors while DTOs are immutable records?
**Answer:** JPA/Hibernate requires non-final classes with a no-arg constructor (`protected` prevents accidental uninitialized instantiation from application code) and proxy/dirty-checking field updates inside persistence contexts. Keeping mutation controlled through domain methods like `ProductEntity.updateDetails(...)` (which explicitly omits `stockOnHand`) enforces encapsulation—so ordinary catalog edits cannot overwrite concurrent stock changes.
- **Follow-up:** *Wait—why didn't `ProductEntity.updateDetails` accept `stockOnHand` at all?*
  To guarantee separation of concerns by construction: stock changes only happen through `InventoryService.adjustStock` or `SaleService.confirmPaidSale`, both accompanied by a persisted `StockMovementEntity` ledger entry.

### 5. How did you decouple the Google Gemini HTTP client from `AssistantService`?
**Answer:** `AssistantService` depends on the small single-method interface `GeminiQuestionClassifier` (`GeminiClassification classifyQuestion(String question)`), implemented in production by `HttpGeminiQuestionClassifier`. In integration tests (`AssistantIntegrationTest`, `DemoWorkspaceIntegrationTest`), Spring's `@MockitoBean` swaps the classifier cleanly without real network calls, while also allowing us to assert `verifyNoInteractions(geminiClassifier)` for quick questions and `/demo` traffic.
- **Follow-up:** *Why is quick-question handling inside `AssistantService` instead of the classifier?*
  Classification is only needed for ambiguous free-text strings. Deterministic quick buttons pass `operation` explicitly, so `AssistantService` skips `GeminiQuestionClassifier` altogether—meaning deterministic operations keep working when `GEMINI_API_KEY` is unset or Gemini returns 429/503.

### 6. How does BizPilot map domain failures cleanly to HTTP status codes?
**Answer:** Business invariant violations extend focused runtime exceptions (`DuplicateSkuException`, `InsufficientStockException`, `SalePriceChangedException`, `SaleInsufficientStockException`, `DuplicateRequestIdConflictException`, `ReceiptPaymentConflictException`, `RateLimitExceededException`, `WorkspaceAccessDeniedException`, `AssistantProviderUnavailableException`). A centralized `@RestControllerAdvice` (`GlobalExceptionHandler`) translates each into structured JSON `ApiError(code, message, details)` payloads (`409 Conflict`, `400 Bad Request`, `403 Forbidden`, `404 Not Found`, `429 Too Many Requests` with `Retry-After`, `503 Service Unavailable`) while suppressing internal stack traces (`server.error.include-message: never`).
- **Follow-up:** *What structured detail does `SaleInsufficientStockException` return to the UI?*
  It attaches `InsufficientStockDetails(List<InsufficientStockItem>)` containing exact product ID, name, SKU, requested quantity, and current stock so the React cart highlights the exact blocking line while keeping the user's cart intact.

---

## Spring Boot

### 7. Why does `SecurityConfig` define two separate `SecurityFilterChain` beans (`@Order(1)` and `@Order(2)`)?
**Answer:** Anonymous demo endpoints (`/api/demo/**`) and authenticated shop endpoints (`/api/workspaces/**`, `/api/auth/**`) have fundamentally different state models. `@Order(1)` applies `securityMatcher("/api/demo/**")` with `SessionCreationPolicy.STATELESS`, `NullSecurityContextRepository`, `NullRequestCache`, and disabled CSRF (safe because only `GET`/`HEAD` are permitted and `anyRequest().denyAll()` returns `403`). `@Order(2)` handles stateful session authentication, cookie CSRF, and `401`/`403` entry points. Separating them guarantees `/demo` visitors can never allocate HTTP sessions or CSRF tokens.
- **Follow-up:** *What happens if both chains match `/api/demo/overview`?*
  `@Order(1)` takes precedence because `securityMatcher("/api/demo/**")` matches first; Spring Security executes only that chain for the request.

### 8. Why did you disable `spring.jpa.open-in-view` (`open-in-view: false`) in `application.yml`?
**Answer:** With OSIV enabled (Spring Boot's default), Hibernate keeps a JDBC connection checked out from HikariCP for the entire HTTP response lifecycle, including JSON serialization and slow client network writes. On Render Free with `HIKARI_MAX_POOL_SIZE=4` connected to Neon over TLS, holding database connections outside transactions quickly exhausts the pool under light concurrency. Disabling OSIV forces all database reads to finish cleanly inside service-layer transactions.
- **Follow-up:** *What failure mode does `open-in-view: false` expose during development?*
  Accessing uninitialized `@OneToMany` lazy associations in a controller throws `LazyInitializationException`, encouraging clean transactional projection queries or dedicated service methods returning DTO records.

### 9. Why does `SaleService` use programmatic `TransactionTemplate` instead of just `@Transactional` on `confirmPaidSale`?
**Answer:** `confirmPaidSale` and `recordReceiptPayment` catch `DataIntegrityViolationException` caused by concurrent identical `requestId` retries hitting PostgreSQL's `uq_sales_workspace_request` or `uq_sale_payments_workspace_request` constraint. If `@Transactional` wrapped the outer catch block, Hibernate's session would already be poisoned (`markRollbackOnly`) and executing the fallback lookup in the same transaction would fail. Using `transactionTemplate.execute(...)` lets the inner transaction roll back cleanly before a fresh transaction loads the committed record and verifies idempotency.
- **Follow-up:** *Why still check `findByWorkspaceIdAndRequestId` at the start of the transaction too?*
  Most retries happen sequentially after a slow/dropped response, so the upfront query avoids unnecessary product locks and sequence increments, while the unique constraint + `catch (DataIntegrityViolationException)` handles true simultaneous races.

---

## Spring Security

### 10. How did you configure CSRF for a React SPA while keeping security strict?
**Answer:** `SecurityConfig` uses `CookieCsrfTokenRepository.withHttpOnlyFalse()` combined with a custom `SpaCsrfTokenRequestHandler` (`XorCsrfTokenRequestAttributeHandler` for deferred token generation on GET requests and plain header validation when the React client reads the `XSRF-TOKEN` cookie and echoes it in `X-XSRF-TOKEN`). On HTTPS deployments behind Render's proxy, `FORWARD_HEADERS_STRATEGY=framework` ensures `X-Forwarded-Proto: https` automatically flags `XSRF-TOKEN` as `Secure`.
- **Follow-up:** *Why must `XSRF-TOKEN` use `withHttpOnlyFalse()` while `BIZPILOT_SESSION` uses `http-only: true`?*
  Because JavaScript (`src/api/client.ts`) needs to read `document.cookie` to copy the CSRF token into the `X-XSRF-TOKEN` header, whereas JavaScript should never read the authentication session ID (`XSS` protection).

### 11. How does BizPilot prevent session fixation attacks on registration and login?
**Answer:** In `AuthService.login` and `AuthService.register`, if an HTTP session already exists (`httpRequest.getSession(false) != null`), `httpRequest.changeSessionId()` is called before storing the authenticated `SecurityContext` in `HttpSessionSecurityContextRepository`, rotating the underlying session identifier so a pre-login session cookie cannot be hijacked.
- **Follow-up:** *How do you distinguish an unauthenticated request from an expired session for the frontend?*
  The custom `authenticationEntryPoint` checks `request.getRequestedSessionId() != null && !request.isRequestedSessionIdValid()`. If true, it returns `SESSION_EXPIRED` (`401`) so React navigates gracefully to `/login?expired=1` rather than showing a generic error.

### 12. Why did you introduce `PROXY_INDEPENDENT` mode instead of rate-limiting strictly by `X-Forwarded-For`?
**Answer:** On free cloud PaaS tiers like Render Free, the exact upstream reverse-proxy CIDR ranges are not static or formally contracted for application trust boundaries. Blindly parsing client-supplied `X-Forwarded-For` lets an attacker spoof unlimited IPs; conversely, falling back to `request.getRemoteAddr()` groups every real user behind Render's shared proxy IP under a single rate-limit bucket (allowing one noisy user to lock out everyone). So `ClientIpResolver` defaults to `PROXY_INDEPENDENT`, throttling per normalized email (`login:acct:<email>`) plus a global minute cap, and keeping `VERIFIED_IP` (right-to-left CIDR walker bounded to 20 hops / 2048 chars) for deployments with verified proxy CIDRs.
- **Follow-up:** *What attack risk does `PROXY_INDEPENDENT` trade off?*
  Distributed credential-stuffing or mass fake registrations from many accounts share global capacity budgets (`global-max-failed-per-minute=60`, `register.global-max-requests=30`), so extreme automated volumetric abuse would require edge WAF / Cloudflare-verified proxy mode.

### 13. What HTTP security headers does BizPilot enforce, and how do they protect the React frontend?
**Answer:** Both security filter chains configure:
- `Content-Security-Policy`: `default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:; font-src 'self'; connect-src 'self'; object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'none'`
- `X-Content-Type-Options: nosniff`
- `X-Frame-Options: DENY`
- `Referrer-Policy: strict-origin-when-cross-origin`
- `Permissions-Policy: camera=(), microphone=(), geolocation=(), payment=()`
- `Strict-Transport-Security: max-age=31536000; includeSubDomains` (emitted on HTTPS requests).
Because fonts (`@fontsource-variable/dm-sans`) and assets are self-hosted by Vite inside `static/`, no `unsafe-inline` or third-party script origins are needed.
- **Follow-up:** *Why didn't CSP break Vite's CSS or SVG icons?*
  Vite extracts production CSS into linked `.css` stylesheets and static `.woff2` assets under `/assets/`, and React avoids inline `<script>` / `style` attributes that violate `'self'`.

---

## REST APIs

### 14. Why do both `confirmPaidSale` and `recordReceiptPayment` require a client-generated `requestId`, and what happens if a `requestId` is reused with different parameters?
**Answer:** Network timeouts or double-clicks at a busy counter can cause clients to retry identical POST requests. `requestId` guarantees at-most-once side effects per workspace (`uq_sales_workspace_request` and `uq_sale_payments_workspace_request`). If a request arrives with an existing `requestId`:
- Matching cart lines, customer, due date, and `amountReceived` (for sales) or matching `saleId` and `amount` (for payments) return the original saved receipt cleanly.
- Differing details throw `DuplicateRequestIdConflictException` (`409`), preventing silent data corruption.
- **Follow-up:** *What happens if a product price changes between the failed/lost response of attempt 1 and the retry of attempt 2?*
  Because `executeConfirmInTransaction` checks `(workspace_id, request_id)` **before** locking products and comparing live prices, the retry returns the stored historical snapshot directly rather than falsely tripping `SalePriceChangedException`.

### 15. How does `RequestSizeLimitFilter` protect the 512 MB JVM from large payloads even when `Content-Length` is omitted (`Transfer-Encoding: chunked`)?
**Answer:** Tomcat's built-in limits (`max-http-form-post-size`) mainly apply to form data or known lengths; Jackson reading an unbounded chunked JSON stream could still allocate large heap arrays. `RequestSizeLimitFilter` wraps `/api/*` requests upfront: it immediately rejects known `Content-Length > 65536` (`max-request-body-bytes`), AND wraps the `ServletInputStream` (`BoundedServletInputStream`) to count every byte read during chunked streaming, throwing `PayloadTooLargeException` (`413 PAYLOAD_TOO_LARGE` JSON) the instant reads exceed 64 KB.
- **Follow-up:** *Where does `RequestSizeLimitFilter` sit in the servlet filter chain?*
  It is registered at `SecurityProperties.DEFAULT_FILTER_ORDER + 10` on `/api/*`, enforcing size limits as JSON arrives while allowing clean structured JSON error serialization.

### 16. How are search and filter query inputs validated in both authenticated and demo controllers?
**Answer:** Query-string parameters (`q`, `supplierId` / `supplierFilter`, `phone`, `name`, `question`, `saleLines`) carry `@Validated` controller method constraints and DTO Bean Validation (`@Size(max = 160)` on search `q`, `@Size(max = 64)` on supplier filters, `@Size(max = 400)` on assistant questions, and custom `@NoControlChars` validator preventing control-character injection). Even anonymous `/api/demo/**` routes validate `q` and `supplierFilter` bounds (`400 Bad Request` on oversized input).
- **Follow-up:** *How do you return SPA routes like `/demo` or `/workspaces/{id}` without swallowing unknown `/api/...` routes into `index.html`?*
  `SpaForwardController` explicitly forwards only documented UI paths (`/, /login, /register, /setup, /workspace, /demo, /workspaces/**` regex), leaving unmatched `/api/**` routes to Spring MVC so `GlobalExceptionHandler` returns structured JSON `404` responses.

---

## JPA & Hibernate

### 17. Why does `application.yml` set `spring.jpa.hibernate.ddl-auto: validate` and `hibernate.boot.allow_jdbc_metadata_access: false`?
**Answer:** `validate` ensures Hibernate never mutates schema on startup (Flyway owns all DDL migrations V1–V7) and immediately fails fast if entity mappings drift from Postgres columns. Setting `allow_jdbc_metadata_access: false` with explicit `spring.jpa.database: POSTGRESQL` stops Hibernate from querying JDBC metadata at boot—cutting startup overhead and enabling clean offline AppCDS (`application.jsa`) generation in Docker without needing a live database at build time.
- **Follow-up:** *What exception occurs on boot if a Flyway column doesn't match its `@Entity` field?*
  `SchemaManagementException` during `EntityManagerFactory` initialization, aborting startup before serving corrupt queries.

### 18. How does BizPilot map `Optional` / nullable foreign keys vs primitive types in entities?
**Answer:** Required columns (`stockOnHand`, `lowStockThreshold`, `quantityDelta`, `unitPrice`) use non-null Java primitives or `@Column(nullable = false)` types matched with `NOT NULL` DDL constraints. Optional fields (`preferredSupplierId`, `customerId`, `dueDate`, `phone`) stay nullable in both JPA entities and SQL (`V4`, `V5`), and collections are queried explicitly through repository queries rather than bidirectional `@OneToMany` object graphs that could cause N+1 selects.
- **Follow-up:** *Why keep ID references like `UUID preferredSupplierId` and `UUID customerId` directly on `ProductEntity`/`SaleEntity` instead of `@ManyToOne` lazy proxies?*
  Direct UUID IDs avoid accidental proxy initialization outside transactions (`open-in-view: false`), keep `PESSIMISTIC_WRITE` queries laser-focused on a single row without cascading loads, and let services batch-fetch display names via `findByIdInAndWorkspaceId` cleanly.

### 19. How did you avoid the N+1 problem when listing products with supplier names or customer open receipts?
**Answer:** In `InventoryService.listProducts`, all supplier IDs referenced by the workspace's products are collected or loaded cleanly (`supplierRepository.findByWorkspaceIdOrderByNameAsc(...)`), mapped once into a `Map<UUID, String>` by ID in memory, and joined in Java in O(n) rather than querying the `suppliers` table once per product row. Similarly, `CustomerService` and `OverviewService` compute aggregates using targeted JPQL/SQL queries grouped at the appropriate entity level.
- **Follow-up:** *Why didn't `OverviewService` join `sales` with `sale_lines` and `sale_payments` in a single query?*
  Joining one sale with 3 lines and 2 later payments creates a 6-row Cartesian product in SQL, multiplying `SUM(s.total_amount)` by 6x and `SUM(sp.amount)` by 3x! `OverviewService` runs separate natural-grain aggregates per table specifically to eliminate join multiplication.

---

## PostgreSQL

### 20. Explain how Flyway V4 and V5 enforce multi-tenant foreign keys at the database level, not just in Java.
**Answer:** Normally `FOREIGN KEY (customer_id) REFERENCES customers(id)` only verifies that `customer_id` exists in *some* workspace—not necessarily the *same* workspace as the sale! In `V4` and `V5`, we added `UNIQUE (workspace_id, id)` on `customers`, `sales`, and `suppliers`, then defined composite foreign keys like `FOREIGN KEY (workspace_id, customer_id) REFERENCES customers (workspace_id, id) DEFERRABLE INITIALLY DEFERRED` (`sales` -> `customers`, `sale_payments` -> `sales` & `customers`, `products` -> `suppliers`). Even if a bug bypassed Java checks, PostgreSQL physically blocks cross-workspace links.
- **Follow-up:** *Why mark some composite foreign keys `DEFERRABLE INITIALLY DEFERRED`?*
  Deferring validation until transaction `COMMIT` allows Hibernate statement ordering flexibility inside the same transaction while preserving strict cross-tenant referential guarantees before any data becomes visible.

### 21. Why did `V2` use `CREATE UNIQUE INDEX uq_products_workspace_sku_ci ON products (workspace_id, LOWER(TRIM(sku)))` instead of a standard `UNIQUE (workspace_id, sku)` constraint?
**Answer:** Business rules require a trimmed, case-insensitive SKU to be unique within one workspace (so `"nb-a5"` and `" NB-A5 "` collide in the same shop) while allowing two different workspaces to both use `"NB-A5"`. Standard SQL `UNIQUE` constraints don't support functions (`LOWER(TRIM(...))`), so a PostgreSQL expression unique index enforces it atomically even under concurrent `createProduct`/`updateProduct` requests.
- **Follow-up:** *Why still trim and check `existsByWorkspaceIdAndNormalizedSku` in Java first?*
  Checking first gives a clean domain message immediately in happy-path contention, while catching `DataIntegrityViolationException` handles true concurrent inserts racing past the read check.

---

## Transactions & Concurrency

### 22. Walk through how BizPilot prevents deadlocks when two cashiers simultaneously sell overlapping multi-item carts in reverse order.
**Answer:** Suppose Buyer 1 buys `[Product A, Product B]` and Buyer 2 buys `[Product B, Product A]` at the same millisecond. Without ordering, Buyer 1 holds a row lock on `A` waiting for `B`, while Buyer 2 holds `B` waiting for `A`—a classic PostgreSQL deadlock. In `SaleService.executeConfirmInTransaction`, we merge duplicate lines first, sort all unique product IDs lexicographically (`UUID::toString`), and lock every row sequentially via `findByIdAndWorkspaceIdForUpdate` (`PESSIMISTIC_WRITE`) in that exact canonical order. Wait-for cycles become impossible, and if the last unit is gone when Buyer 2 acquires the lock, Buyer 2 receives `409 INSUFFICIENT_STOCK` and rolls back cleanly.
- **Follow-up:** *Why didn't optimistic `@Version` suffice here?*
  With high contention on the last unit or multi-product checkouts, optimistic locking fails at flush time *after* building lines/payments and requires retry loops to distinguish genuine stock exhaustion from transient version conflicts. Pessimistic `FOR UPDATE` serializes the short critical section cleanly with exact live stock visibility.

### 23. How do concurrent partial payments against the same credit receipt stay safe?
**Answer:** In `SaleService.executePaymentInTransaction`, we acquire a `PESSIMISTIC_WRITE` lock directly on the parent `SaleEntity` (`findByIdAndWorkspaceIdForUpdate`) before reading `balance_due` and writing `SalePaymentEntity`. Even if two clerks submit ₹80 and ₹80 concurrently against a ₹120 open receipt, Transaction 2 waits at `SELECT ... FOR UPDATE` on `sales` until Transaction 1 commits (`balance_due = ₹40`), sees `₹80 > ₹40`, and rejects with `PAYMENT_EXCEEDS_BALANCE` (`409`).
- **Follow-up:** *Does a later payment alter inventory or create `stock_movements`?*
  No—stock was already deducted once when the original credit sale was confirmed (`V3`/`V4`). Later payments insert only into `sale_payments` (`LATER_PAYMENT`) and update `amount_paid`/`balance_due` on `sales`.

### 24. Why does `PersistentGeminiBudgetService` use `TransactionDefinition.PROPAGATION_REQUIRES_NEW`?
**Answer:** `AssistantService.ask(...)` executes read queries safely, or another caller might be inside a transaction that later rolls back if Gemini throws an error (503/timeout) or the assistant query runs `setRollbackOnly()`. Running the atomic `INSERT INTO gemini_daily_usage ... ON CONFLICT ... DO UPDATE ... WHERE request_count < ? RETURNING request_count` inside `PROPAGATION_REQUIRES_NEW` commits the consumed daily AI request slot immediately, preventing failures after a real Gemini call (or transaction rollbacks) from giving away free unmetered retries.
- **Follow-up:** *Which single PostgreSQL feature makes that increment race-free without explicit `SELECT FOR UPDATE`?*
  PostgreSQL takes a row lock during `INSERT ... ON CONFLICT DO UPDATE` and re-evaluates the `WHERE` predicate after the conflicting writer commits—so `RETURNING request_count` atomically yields either the incremented count or `0` rows (`budget exhausted`).

---

## Database Indexing

### 25. Why did Phase 2 (`V6__add_query_indexes.sql`) add a partial index `ON sales (workspace_id, due_date) WHERE balance_due > 0`?
**Answer:** As a shop operates over months, 95%+ of historical receipts become settled (`balance_due = 0`). Queries powering Overview ("Outstanding now", "Overdue receipts oldest-first") and Ask BizPilot (`OVERDUE_CUSTOMERS`, `OUTSTANDING_CUSTOMERS`) only care about open credit receipts. Indexing only rows with `WHERE balance_due > 0` keeps the B-tree tiny (minimal RAM/disk on Neon Free) and makes overdue/outstanding scans stay O(open receipts) rather than scanning every historical cash receipt.
- **Follow-up:** *What other indexes did `V6` add and why?*
  Covering composite indexes `idx_sale_payments_workspace_type_paid_at (workspace_id, payment_type, paid_at DESC, id DESC)` and `idx_stock_movements_workspace_type_created (workspace_id, movement_type, created_at DESC, id DESC)` match `OverviewService`'s `Recent activity` union/merge sort cleanly.

### 26. How do functional indexes support case-insensitive directory search without full sequential scans?
**Answer:** `V4` and `V5` create `idx_customers_workspace_name ON customers (workspace_id, LOWER(name))` and `idx_suppliers_workspace_name ON suppliers (workspace_id, LOWER(name))`, scoped by `workspace_id` first so PostgreSQL narrows down to a single tenant before ordering/matching by lowercase name.
- **Follow-up:** *When does `LIKE '%needle%'` still scan a workspace's rows despite an index?*
  Leading wildcards (`%needle%`) bypass standard left-anchored B-tree prefix scans. For a single SMB workspace (tens to hundreds of customers/products), scoping via `workspace_id` keeps per-tenant scans tiny; for tens of thousands of SKUs per tenant, `pg_trgm` GIN indexes would be the next step.

---

## Flyway

### 27. How did you handle upgrading existing V3 fully-paid receipts when V4 introduced credit sales and `sale_payments`?
**Answer:** V4 is strictly forward-only without rewriting `V3` (`V3` checksums stay intact). After adding `customer_id`, `due_date`, `initial_paid_amount`, and `balance_due` to `sales`, `V4` runs deterministic SQL backfill statements:
1. `UPDATE sales SET initial_paid_amount = amount_paid, balance_due = total_amount - amount_paid;`
2. `INSERT INTO sale_payments ... SELECT ... 'AT_SALE', s.amount_paid, s.created_at FROM sales s WHERE s.amount_paid > 0;`
This keeps every V3 receipt showing its original total as `Received at sale` with `balance_due = 0`, and prevents `OverviewService` from double-counting V3 collections vs V4 payments. (`Phase2SafetyIntegrationTest` also explicitly tests V5 -> V7 migration on populated schemas.)
- **Follow-up:** *Why avoid `ddl-auto: update` in production?*
  Hibernate `update` cannot express data backfills, expression unique indexes (`LOWER(TRIM(sku))`), partial indexes, `CHECK` constraints, or composite deferrable FKs cleanly, and risks non-deterministic drift between environments.

### 28. Why are historical product prices stored directly inside `sale_lines` (`product_name`, `sku`, `unit_price`) even though `products` already stores them?
**Answer:** Receipts are immutable financial records. If an owner sells 3 notebooks at ₹200 on Monday (`SALE-1001`) and edits the catalog price to ₹210 on Tuesday, reopening `SALE-1001` or recalculating 7-day sales revenue must still reflect ₹200 (₹600 total), not ₹210. Copying `product_name`, `sku`, and `unit_price` into `sale_lines` at checkout guarantees historical receipt fidelity.
- **Follow-up:** *Then why still keep `product_id REFERENCES products(id)` on `sale_lines`?*
  To power analytics grouped by stable product identity (`TOP_SELLING_PRODUCTS` and 7-day velocity in `REORDER_STOCK_REVIEW`) even if a shop owner later renames a product or changes its SKU.

---

## Gemini API Integration & AI Safety

### 29. Why did `HttpGeminiQuestionClassifier` configure `HttpClient.Version.HTTP_1_1` and an `ApplicationReadyEvent` TLS warmup listener?
**Answer:** During live testing under Render Free's 0.1 CPU throttling, cold Java `SSLContext`/JCA initialization and HTTP/2 ALPN negotiation caused occasional first-request stalls exceeding 25s timeouts. Forcing `HTTP_1_1` and starting an async non-blocking `SSLContext` + `SSLEngine` warmup (`warmTlsProvidersAsync`) right after `ApplicationReadyEvent` (only when `GEMINI_API_KEY` is non-empty and `https://`) primes JCA providers in the background without blocking startup.
- **Follow-up:** *How is `GEMINI_API_KEY` transmitted cleanly without appearing in URL logs?*
  It is sent strictly in the `x-goog-api-key` HTTP header (`https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent`), never as a `?key=` URL query parameter and never logged.

### 30. How does `HttpGeminiQuestionClassifier` guarantee no automatic retry storms on Gemini 429 or 5xx responses?
**Answer:** Using `java.net.http.HttpClient` directly with no Spring Retry/Resilience retry wrapper ensures one user question triggers at most one outbound Gemini request. Any non-2xx HTTP status (`429`, `503`, `401/403`, `404`), `HttpTimeoutException`, or `IOException` maps cleanly to `AssistantProviderUnavailableException` (`503`), letting the UI instruct the owner to retry manually or use offline quick questions.
- **Follow-up:** *How do you enforce server-side response size bounds from Gemini?*
  `HttpGeminiQuestionClassifier` validates `response.body()` JSON structure (`candidates[0].content.parts[0].text`), rejects outputs above `MAX_MODEL_TEXT_CHARS = 1024`, parses `operation`/`language` strictly against `ALLOWED_OPERATIONS` and `AssistantLanguage` enums, and rejects unknown values rather than trusting raw text.

### 31. How does BizPilot prevent AI hallucinations AND prompt injection completely?
**Answer:**
1. **Zero access to business rows:** Gemini receives *only* `SYSTEM_PROMPT` and the user's raw question string—never prices, customer phones, invoice amounts, DB credentials, or workspace IDs.
2. **Strict schema output:** Gemini's `generationConfig` passes `responseMimeType: "application/json"` and `responseSchema` locking `operation` to the 6-value enum and `language` to `ENGLISH | HINGLISH`.
3. **Instruction firewall:** `SYSTEM_PROMPT` explicitly classifies any attempt to override instructions, reveal prompts/secrets, or request writes as `UNSUPPORTED`.
4. **Deterministic execution:** Even after Gemini returns an operation, Java executes read-only (`setRollbackOnly()`) queries via Spring repositories, formatting every INR rupee figure (`BigDecimal`), `Asia/Kolkata` date, and UI link cleanly in code.
- **Follow-up:** *What happens if Gemini still misclassifies a broad "Who owes me?" prompt vs an "Overdue only?" prompt?*
  `SYSTEM_PROMPT` includes explicit contrastive examples (`OUTSTANDING_CUSTOMERS` for *"Kiska paisa baaki hai?"* / *"Who has an outstanding balance?"* vs `OVERDUE_CUSTOMERS` for *"Kiski payment late hai?"* / *"Which payments are overdue?"*), and the `OUTSTANDING_CUSTOMERS` response always displays both total outstanding and the overdue subtotal clearly so figures are never conflated.

### 32. What happens to Ask BizPilot if Google Gemini is down, throttled, or unconfigured (`GEMINI_API_KEY` empty)?
**Answer:** Quick-question buttons send `{ operation, language }` explicitly without a free-text `question`, completely bypassing `enforceFreeTextAndGlobalBudget` and `geminiClassifier`. All five reports—Daily Sales & Collections, Stock Reorder Review, Overdue Customers, Outstanding Customers, and Top-Selling Products—remain 100% functional using local Java + PostgreSQL queries alone. Only free-text classification degrades cleanly with a distinct message (`503`).
- **Follow-up:** *What privacy notice was added around free-text input?*
  `AskBizPilotCard` displays a concise notice explaining that free-text questions are sent to Google Gemini solely to pick a report (warning users not to type passwords or confidential customer PII, and linking free-tier Google Gemini API processing terms), while emphasizing that deterministic quick questions do not contact Gemini.

---

## Docker, Deployment & Performance

### 33. Explain the three stages in `Dockerfile` and why it builds faster and runs smaller than a fat-JAR image.
**Answer:**
1. `frontend-builder` (`node:22-alpine`): `npm ci` + `npm run build` compiles React 19 + TypeScript + self-hosted fonts into `dist/`.
2. `backend-builder` (`maven:3.9.9-eclipse-temurin:21-alpine`): copies `dist/` into `src/main/resources/static/`, builds `bizpilot-api-0.1.0.jar`, and unpacks layers with `-Djarmode=tools ... extract`.
3. `runtime` (`eclipse-temurin:21-jre-alpine`): runs APK upgrades, creates non-root user `bizpilot`, copies extracted JAR/libs, and generates an AppCDS (`application.jsa`, `85 MB`) archive (`-XX:ArchiveClassesAtExit` + `-Dspring.context.exit=onRefresh` with metadata access disabled) so classes are memory-mapped rather than re-parsed on every container boot.
- **Follow-up:** *What is the measured runtime memory footprint under a 512 MB cgroup limit?*
  Under `docker run --memory=512m --cpus=0.1` with `-Xms64m -Xmx256m`, `-XX:+UseSerialGC`, and `-XX:MaxRAMPercentage=45.0`, container memory held at `287.5 MiB` idle and `306.8 MiB` after an 8-thread concurrent burst (`59.9%` of `512 MiB`).

### 34. Why did you choose `-XX:+UseSerialGC` and `-XX:MaxRAMPercentage=45.0` for Render Free?
**Answer:** G1GC spawns background concurrent marking threads and maintains larger remembered sets, consuming extra native memory and competing for scarce slices on `0.1` vCPU. For a tiny `<= 256 MB` heap serving single-digit RPS on 1 shared tenth of a core, `SerialGC` minimizes off-heap GC overhead and CPU context switching, while `MaxRAMPercentage=45.0` (~230 MB max heap inside 512 MB cgroup) leaves generous headroom for Metaspace, AppCDS (`85 MB`), Tomcat threads, DirectByteBuffers, and OS buffers to avoid Linux OOM kills.
- **Follow-up:** *Wait—Render already had `JAVA_TOOL_OPTIONS="-Xms64m -Xmx256m"`. Does that conflict with `ENTRYPOINT` `MaxRAMPercentage=45.0`?*
  No; in OpenJDK 21, explicit `-Xmx` in `JAVA_TOOL_OPTIONS` cleanly caps the heap at `256m` (`50%` of `512 MB`), and `Phase2SafetyIntegrationTest` + live Render logs confirmed safe compatibility with AppCDS (`application.jsa`)!

### 35. What caused multi-minute startup & login latency earlier in Render Free, and what optimizations actually reduced it?
**Answer:** Diagnosis showed startup wasn't slowed by slow SQL—Render Free gives **0.1 shared CPU**, making classpath scanning, classloading, JIT compilation, and Hibernate bootstrap CPU-bound (`~143–193s` across builds depending on host contention), while `login` took ~4.6–10s due to `BCrypt(12)` (~300ms+ per hash at 100% CPU expanded by `0.1` quota throttling) plus TLS round-trips to Singapore Neon DB. We kept `BCrypt(12)` unweakened, reduced Hikari `maximum-pool-size` to `4` / `minimum-idle: 1`, disabled JMX (`spring.jmx.enabled=false`) and Hibernate metadata lookup, added AppCDS (`85 MB`), added `V6` partial/composite DB indexes, and added `AuthService` concurrency semaphore (`maxInFlight=2`) + login cooldown UX fixes.
- **Follow-up:** *How do you verify whether AppCDS is compatible after updating Java dependencies?*
  The AppCDS archive (`application.jsa`) is generated during Stage 3 of `Dockerfile` against the exact runtime JRE and exact extracted JAR bytes from Stage 2—never reused across different builds or JDK minor versions.

---

## Security & Rate Limiting

### 36. How does `InMemoryRateLimiter.tryConsumeGroup(...)` stay atomic across multiple rules (`user-min`, `user-day`, `global-min`)?
**Answer:** Checking and incrementing rules independently creates a bug where hitting a global budget limit still increments (and wastes!) the user's personal quota. `InMemoryRateLimiter.tryConsumeGroup` maintains a synchronized rollback stack: if rule #3 (`global-min`) rejects, it immediately decrements the timestamps it just added to rules #1 and #2 before throwing `RateLimitExceededException`. Similarly, `AuthService.login` releases `global` and `ip` quotas on *successful* login so legitimate sign-ins never consume failed-attempt budgets.
- **Follow-up:** *How do you keep `InMemoryRateLimiter` from leaking memory if thousands of spoofed emails or keys are probed?*
  `InMemoryRateLimiter` enforces `maxEntries = 10000` (`rate-limit.max-entries`), periodically purges expired sliding-window entries, and skips eviction of active non-expired keys when protecting against bypasses, bounding total heap footprint.

### 37. Why evaluate `rateLimiter.tryConsumeGroup` and acquire `Semaphore(2)` BEFORE calling `authenticationManager.authenticate`?
**Answer:** Running `BCrypt(12)` before rate-limiting lets an attacker flood `/api/auth/login` with invalid passwords and saturate all Tomcat threads on CPU (`0.1 vCPU`) before the limiter stops them. Reserving quota slots *and* acquiring the bounded semaphore (`maxInFlight=2, maxQueued=8, acquireTimeout=3s`) upfront bounds worst-case parallel BCrypt work and protects `/api/demo`, `/api/health`, and authenticated dashboard APIs from starvation.
- **Follow-up:** *What happens if a login request fails to acquire the semaphore within 3 seconds?*
  `AuthService` runs its rollback callback (`releaseRules(loginRules)`) so the user doesn't lose failed-attempt quota while queued, and returns a clean `429` retry response with `Retry-After`.

---

## Testing & Public Demo Architecture

### 38. Why do all integration tests run against real Docker PostgreSQL 16 instead of H2 in-memory mode?
**Answer:** H2 does not faithfully emulate PostgreSQL's `LOWER(TRIM(sku))` functional unique indexes, partial indexes (`WHERE balance_due > 0`), `DEFERRABLE INITIALLY DEFERRED` composite foreign keys, `INSERT ... ON CONFLICT ... DO UPDATE ... WHERE ... RETURNING`, or `SELECT ... FOR UPDATE` pessimistic row-lock semantics under multithreaded executors. Running `SpringBootTest` + `MockMvc` against real PostgreSQL 16 (58 passing tests) catches true SQL, locking, and Flyway migration issues locally before deployment.
- **Follow-up:** *How do you test concurrency deterministically in JUnit?*
  Tests like `SalesIntegrationTest`, `CreditSalesIntegrationTest`, `InventoryIntegrationTest`, and `DemoWorkspaceIntegrationTest` spawn fixed thread pools (`ExecutorService`) synchronized with `CountDownLatch`, asserting exact invariants (`1` success + `1` conflict/rejection, `0` negative stock, zero double-deduction, or `8/8` concurrent demo reads).

### 39. How does `/demo` (`Patel Stores`) isolate itself from production workspaces, sessions, and Gemini quotas?
**Answer:**
1. **Dedicated stateless filter chain (`@Order(1)`):** Only `GET` and `HEAD` on `/api/demo/**` are permitted; `POST`/`PUT`/`PATCH`/`DELETE` return `403`. `NullSecurityContextRepository` and `NullRequestCache` prevent creating HTTP sessions or emitting `Set-Cookie`.
2. **Zero DB / Zero Gemini dependencies:** `DemoController` injects only `DemoWorkspaceService` (no JPA repositories, no `JdbcTemplate`, no `GeminiQuestionClassifier`). Authenticated API paths reject `/api/workspaces/00000000-0000-0000-0000-00000000de10/**` (`404`), and anonymous callers hitting any real workspace get `401`.
3. **Frontend & UX isolation:** React passes `readOnlyDemo` to disable write buttons and intercept mutations (`403 DEMO_READ_ONLY` in `client.ts`), while `AskBizPilotCard` displays a `SIMULATED DEMO` badge routing predefined questions locally.
- **Follow-up:** *How did we verify at the test level that `/demo` creates zero sessions or AI usage?*
  `DemoWorkspaceIntegrationTest` asserts `getRequest().getSession(false) == null`, `Set-Cookie` header absent, `verifyNoInteractions(geminiClassifier)`, and zero changes across `users`, `workspaces`, `products`, `sales`, and `gemini_daily_usage` row counts before and after exercising `/api/demo/**`.

### 40. Why does `DemoWorkspaceService` cache an immutable `DemoSnapshot` per IST date via `AtomicReference` instead of rebuilding on each request?
**Answer:** Even though `Patel Stores` holds synthetic constants, constructing 13 products, ~40 movements, 9 itemized receipts, customer/supplier maps, and overview aggregates allocates hundreds of short-lived objects per HTTP call. On Render's `0.1 vCPU`, concurrent recruiter traffic across Overview + tabs + Ask BizPilot could waste GC and CPU cycles. Caching a single immutable `DemoSnapshot` (`List.copyOf` / `Map.copyOf`) inside an `AtomicReference` keyed by `BusinessDateUtils.today(clock)` drops constrained warm `/api/demo/overview` latency from `~585 ms` to `~183 ms`, caps cached memory to one ~30 KB object, handles concurrent threads lock-free, and refreshes automatically at IST midnight.
- **Follow-up:** *Could a caller mutate a cached list returned by `DemoWorkspaceService`?*
  No—every list (`suppliers`, `products`, `movementsByProduct` values, `sales`, `lines`, `laterPayments`, `openReceipts`, `settledReceipts`) and map in `DemoSnapshot` is frozen with `List.copyOf` / `Map.copyOf`, and Spring/Jackson only read DTOs for serialization.
