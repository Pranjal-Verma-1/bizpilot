# BizPilot — Technical Architecture

This document describes the production architecture of **BizPilot** as implemented on commit `1c68852` (Spring Boot `3.5.16`, Java `21`, PostgreSQL `16` with Flyway `V1–V7`, React `19`, TypeScript, Vite `8`).

Every diagram and table reflects actual classes, database migrations, HTTP routes, and runtime safeguards in the repository.

---

## 1. Overall System Architecture

BizPilot runs as a **single-origin modular monolith** inside one container: Spring Boot serves both the compiled React SPA (`classpath:/static/`) and `/api/**` JSON endpoints, eliminating cross-origin cookie issues.

```mermaid
flowchart TB
    Browser["Browser Client (React 19 SPA)"]

    subgraph Edge["Render Edge Proxy (HTTPS Termination)"]
        Proxy["Reverse Proxy (X-Forwarded-Proto / X-Forwarded-For)"]
    end

    subgraph Container["Single Docker Container (512 MB RAM / 0.1 vCPU, AppCDS + SerialGC)"]
        Filters["Servlet Filters: ClientIpCaptureFilter -> ForwardedHeaderFilter -> RequestSizeLimitFilter (64 KB)"]
        Chain1["SecurityChain @Order(1): /api/demo/** (STATELESS, GET/HEAD only)"]
        Chain2["SecurityChain @Order(2): /api/auth/**, /api/workspaces/** (Session + Cookie CSRF)"]
        SPA["SpaForwardController (/, /demo, /login, /register, /workspace, /workspaces/**)"]

        subgraph CoreServices["Domain & AI Services"]
            DemoSvc["DemoWorkspaceService (In-memory Patel Stores snapshot)"]
            AuthSvc["AuthService (BCrypt 12 + Semaphore 2)"]
            BizSvc["Inventory / Sale / Customer / Supplier / Overview Services"]
            AiSvc["AssistantService -> HttpGeminiQuestionClassifier + PersistentGeminiBudgetService"]
        end
    end

    DB[("Neon PostgreSQL 16 (Flyway V1-V7, Hikari max 4)")]
    Gemini["Google Gemini Developer API (v1beta/models/gemini-3.5-flash-lite:generateContent)"]

    Browser -->|"HTTPS (Same Origin)"| Proxy
    Proxy --> Filters
    Filters --> Chain1
    Filters --> Chain2
    Filters --> SPA
    Chain1 --> DemoSvc
    Chain2 --> AuthSvc
    Chain2 --> BizSvc
    Chain2 --> AiSvc
    AuthSvc --> DB
    BizSvc --> DB
    AiSvc -->|"Read-only queries + atomic daily budget"| DB
    AiSvc -->|"HTTP/1.1 + x-goog-api-key (25s timeout)"| Gemini
```

---

## 2. Backend Controller, Service & Repository Layers

Every authenticated business operation enforces workspace ownership (`WorkspaceService.requireOwnedWorkspace`) before touching domain tables, keeping tenant scoping inside the service layer rather than relying solely on controller path variables.

```mermaid
flowchart LR
    subgraph Controllers["REST Controllers (@RestController / @Validated)"]
        AC["AuthController (/api/auth)"]
        WC["WorkspaceController (/api/workspaces)"]
        IC["InventoryController (/products)"]
        SC["SaleController (/sales)"]
        CC["CustomerController (/customers)"]
        SuC["SupplierController (/suppliers)"]
        OC["OverviewController (/overview)"]
        AsC["AssistantController (/assistant/ask)"]
        DC["DemoController (/api/demo)"]
    end

    subgraph Services["Service Layer"]
        AS["AuthService + ClientIpResolver + InMemoryRateLimiter"]
        WS["WorkspaceService"]
        IS["InventoryService"]
        SS["SaleService"]
        CS["CustomerService"]
        SuS["SupplierService"]
        OS["OverviewService"]
        AsS["AssistantService + PersistentGeminiBudgetService + HttpGeminiQuestionClassifier"]
        DS["DemoWorkspaceService (Zero DB / Zero Gemini)"]
    end

    subgraph Repos["Spring Data JPA & JDBC"]
        UR["UserRepository"]
        WR["WorkspaceRepository"]
        PR["ProductRepository + StockMovementRepository"]
        SR["SaleRepository + SaleLineRepository + SalePaymentRepository"]
        CR["CustomerRepository"]
        SuR["SupplierRepository"]
        JDBC["JdbcTemplate (gemini_daily_usage)"]
    end

    AC --> AS --> UR
    AS --> WR
    WC --> WS --> WR
    IC --> IS --> PR
    IS --> WS
    IS --> SuR
    SC --> SS --> SR
    SS --> PR
    SS --> CR
    SS --> WS
    CC --> CS --> CR
    CS --> SR
    SuC --> SuS --> SuR
    SuS --> PR
    OC --> OS --> SR
    OS --> PR
    OS --> CR
    AsC --> AsS --> OS
    AsS --> PR
    AsS --> SR
    AsS --> CR
    AsS --> SuR
    AsS --> JDBC
    DC --> DS
```

---

## 3. Database Entity-Relationship Diagram (Flyway V1–V7)

All monetary amounts use exact `NUMERIC(12, 2)` columns (`BigDecimal` in Java). Cross-table tenant integrity is enforced in PostgreSQL via composite `UNIQUE (workspace_id, id)` keys and `DEFERRABLE INITIALLY DEFERRED` workspace foreign keys (`V4`, `V5`), while `V6` adds covering and partial indexes (`WHERE balance_due > 0`) to optimize dashboard and activity queries.

```mermaid
erDiagram
    users {
        uuid id PK
        varchar full_name
        varchar email UK
        varchar password_hash
        timestamptz created_at
    }

    workspaces {
        uuid id PK
        uuid owner_id FK
        varchar business_name
        timestamptz created_at
    }

    suppliers {
        uuid id PK
        uuid workspace_id FK
        varchar name
        varchar contact_person
        varchar phone
        varchar notes
        timestamptz created_at
        timestamptz updated_at
    }

    products {
        uuid id PK
        uuid workspace_id FK
        uuid preferred_supplier_id FK
        varchar name
        varchar sku
        numeric selling_price
        integer stock_on_hand
        integer low_stock_threshold
        timestamptz created_at
        timestamptz updated_at
    }

    stock_movements {
        uuid id PK
        uuid workspace_id FK
        uuid product_id FK
        uuid sale_id FK
        varchar movement_type
        integer quantity_delta
        integer balance_before
        integer balance_after
        varchar reason
        timestamptz created_at
    }

    customers {
        uuid id PK
        uuid workspace_id FK
        varchar name
        varchar phone
        timestamptz created_at
        timestamptz updated_at
    }

    sales {
        uuid id PK
        uuid workspace_id FK
        uuid customer_id FK
        varchar request_id
        varchar sale_reference
        numeric total_amount
        numeric initial_paid_amount
        numeric amount_paid
        numeric balance_due
        date due_date
        timestamptz created_at
    }

    sale_lines {
        uuid id PK
        uuid workspace_id FK
        uuid sale_id FK
        uuid product_id FK
        varchar product_name
        varchar sku
        numeric unit_price
        integer quantity
        numeric line_total
        integer line_order
    }

    sale_payments {
        uuid id PK
        uuid workspace_id FK
        uuid sale_id FK
        uuid customer_id FK
        varchar request_id
        varchar payment_type
        numeric amount
        timestamptz paid_at
    }

    gemini_daily_usage {
        date usage_date PK
        integer request_count
        timestamptz updated_at
    }

    users ||--o| workspaces : "owns (uq_workspaces_owner)"
    workspaces ||--o{ suppliers : "contains"
    workspaces ||--o{ products : "contains"
    suppliers o|--o{ products : "preferred_supplier_id (workspace FK)"
    products ||--o{ stock_movements : "tracks"
    workspaces ||--o{ customers : "contains"
    workspaces ||--o{ sales : "records"
    customers o|--o{ sales : "credit customer (required if balance_due > 0)"
    sales ||--|{ sale_lines : "itemized snapshots"
    products ||--o{ sale_lines : "sold in"
    sales o|--o{ stock_movements : "SALE deductions"
    sales ||--o{ sale_payments : "AT_SALE & LATER_PAYMENT"
    customers o|--o{ sale_payments : "pays"
```

---

## 4. Authentication, CSRF & Session Lifecycle

Authentication uses stateful `HttpOnly` sessions (`BIZPILOT_SESSION`), double-submit cookie CSRF (`XSRF-TOKEN` / `X-XSRF-TOKEN` via `SpaCsrfTokenRequestHandler`), session-ID rotation to prevent fixation, and an in-flight `Semaphore(2)` before `BCryptPasswordEncoder(12)`.

```mermaid
sequenceDiagram
    actor User as Browser / React SPA
    participant Sec as SecurityFilterChain (@Order 2)
    participant Auth as AuthService
    participant RL as InMemoryRateLimiter + Semaphore(2)
    participant DB as PostgreSQL (users / workspaces)

    User->>Sec: GET /api/auth/csrf
    Sec-->>User: 200 OK (Set-Cookie XSRF-TOKEN, HttpOnly=false)

    User->>Sec: POST /api/auth/login + Header X-XSRF-TOKEN
    Sec->>Sec: SpaCsrfTokenRequestHandler validates CSRF token
    Sec->>Auth: login(normalizedEmail, password)
    Auth->>RL: tryConsumeGroup(loginRules) BEFORE BCrypt
    alt Rate limit exceeded
        RL-->>User: 429 Too Many Requests + Retry-After + structured JSON
    else Allowed
        Auth->>RL: acquire(Semaphore maxInFlight=2, queue=8, timeout=3s)
        Auth->>DB: findByEmail(normalizedEmail) + BCrypt(12) verify
        alt Invalid credentials
            DB-->>Auth: mismatch (failed quota stays consumed)
            Auth-->>User: 401 UNAUTHORIZED
        else Authenticated
            Auth->>RL: releaseReserved(global/ip) & reset(account bucket)
            Auth->>Sec: httpRequest.changeSessionId() + HttpSessionSecurityContextRepository
            Sec-->>User: 200 OK + BIZPILOT_SESSION (HttpOnly, SameSite=Lax)
        end
    end

    User->>Sec: POST /api/auth/logout + X-XSRF-TOKEN
    Sec->>Auth: SecurityContextLogoutHandler (invalidate session)
    Sec-->>User: 200 OK
```

---

## 5. Paid & Credit Sale Transaction Flow

`SaleService.confirmPaidSale` runs the entire sale inside one ACID `TransactionTemplate`, combining consistent lock ordering, server-side price validation, exact `BigDecimal` arithmetic, credit/customer invariants, and `(workspace_id, request_id)` idempotency.

```mermaid
sequenceDiagram
    actor Owner as Workspace Owner
    participant Ctrl as SaleController
    participant Svc as SaleService
    participant DB as PostgreSQL

    Owner->>Ctrl: POST /api/workspaces/{wsId}/sales (requestId, items, customerId, amountReceived, dueDate)
    Ctrl->>Svc: confirmPaidSale(wsId, userId, request)
    Svc->>DB: requireOwnedWorkspace(wsId, userId)
    Svc->>DB: Check existing sales by (workspace_id, request_id)
    alt Retry with matching requestId
        DB-->>Svc: Existing sale found
        Svc->>Svc: verifyExistingSaleMatchesRequest (or 409 conflict)
        Svc-->>Owner: Return original SaleReceiptResponse
    else New requestId
        Svc->>Svc: Merge duplicate cart product IDs & sort UUIDs lexicographically
        loop For each sorted productId
            Svc->>DB: SELECT ... FROM products WHERE id=? AND workspace_id=? FOR UPDATE
        end
        Svc->>Svc: Compare DB sellingPrice vs expectedUnitPrice
        alt Price changed since review
            Svc-->>Owner: 409 SALE_PRICE_CHANGED (revised totals, roll back)
        else Insufficient stock on any line
            Svc-->>Owner: 409 INSUFFICIENT_STOCK (items needing attention, roll back)
        else Validated
            Svc->>Svc: Check balanceDue == 0 OR customer != null
            Svc->>DB: nextval('sale_reference_seq') -> SALE-####
            Svc->>DB: INSERT sales + sale_payments (AT_SALE if initialPaid > 0)
            Svc->>DB: UPDATE products stock_on_hand + INSERT sale_lines + stock_movements (SALE)
            DB-->>Svc: COMMIT
            Svc-->>Owner: 201 Created (SaleReceiptResponse snapshot)
        end
    end
```

---

## 6. Inventory Stock Deduction & Concurrency Control

Ordinary metadata updates (`updateProduct`), manual stock adjustments (`adjustStock`), and counter/credit sales (`confirmPaidSale`) all acquire row-level `LockModeType.PESSIMISTIC_WRITE` locks on the `products` row—while keeping `stock_on_hand` immutable during ordinary price/name edits so a price edit can never overwrite a concurrent sale's stock count.

```mermaid
flowchart TD
    Req["Incoming Write Request (Owned Workspace Verified)"]

    Req -->|"PATCH /products/{id} (Metadata Edit)"| LockEdit["Acquire FOR UPDATE lock on ProductEntity"]
    LockEdit --> UpdateMeta["Update name, trimmed SKU, selling_price, threshold, preferred_supplier_id (stock_on_hand untouched)"]
    UpdateMeta --> Commit1["Commit Transaction"]

    Req -->|"POST /products/{id}/adjustments (Manual Change)"| CheckDelta["Verify signed delta != 0 & non-blank reason"]
    CheckDelta --> LockAdj["Acquire FOR UPDATE lock on ProductEntity"]
    LockAdj --> GuardNeg["Check balanceBefore + delta >= 0"]
    GuardNeg -->|"Would be < 0"| Reject["Throw InsufficientStockException (409 Conflict)"]
    GuardNeg -->|">= 0"| SaveAdj["Save new stock_on_hand + StockMovementEntity (ADJUSTMENT)"]

    Req -->|"POST /sales (Multi-Item Sale)"| SortUUID["Sort unique productIds lexicographically (Deadlock Prevention)"]
    SortUUID --> LockMulti["Acquire FOR UPDATE locks sequentially in sorted UUID order"]
    LockMulti --> VerifyAll["Validate every line price & stock_on_hand"]
    VerifyAll -->|"Any failure"| Rollback["Rollback entire sale transaction"]
    VerifyAll -->|"All pass"| DeductAll["Deduct stock_on_hand + record SALE movements with sale_id"]
```

---

## 7. Partial & Later Payment Flow

Credit sales allow zero or partial payment at checkout (`AT_SALE`) and later installments (`LATER_PAYMENT`) recorded against individual open receipts. Concurrent payments against the same receipt serialize on the locked `sales` row so their combined sum can never exceed `balance_due`.

```mermaid
sequenceDiagram
    actor Owner as Workspace Owner
    participant Svc as SaleService
    participant DB as PostgreSQL (sales / sale_payments)

    Owner->>Svc: POST /api/workspaces/{wsId}/sales/{saleId}/payments (requestId, amount)
    Svc->>DB: requireOwnedWorkspace(wsId, userId)
    Svc->>DB: Check sale_payments by (workspace_id, request_id)
    alt Existing payment with same requestId
        Svc->>Svc: verifyRetryMatchesPayment (409 if saleId or amount differs)
        Svc-->>Owner: Return current SaleReceiptResponse
    else New payment request
        Svc->>DB: SELECT ... FROM sales WHERE id=? AND workspace_id=? FOR UPDATE
        alt balance_due <= 0 or amount > balance_due
            Svc-->>Owner: 409 RECEIPT_ALREADY_PAID / PAYMENT_EXCEEDS_BALANCE (Rollback)
        else Valid amount <= balance_due
            Svc->>DB: INSERT sale_payments (LATER_PAYMENT, paid_at = clock.instant())
            Svc->>DB: UPDATE sales SET amount_paid = amount_paid + amt, balance_due = balance_due - amt
            Note over DB: No new sale_lines or stock_movements created
            DB-->>Svc: COMMIT
            Svc-->>Owner: 200 OK (Updated SaleReceiptResponse with laterPayments history)
        end
    end
```

*(Note on overdue rules: `BusinessDateUtils.today(clock)` resolves the `Asia/Kolkata` business date. An unpaid receipt with `balance_due > 0` becomes overdue only when `due_date < businessDate`; `due_date == businessDate` and undated receipts stay non-overdue outstanding.)*

---

## 8. Gemini Intent Classification & Grounded Answer Generation

To eliminate LLM hallucinations and prevent external exposure of customer PII or financial rows, Gemini only classifies the user's question string into a closed enum + language; all numeric calculations, date windows, and deep links are produced deterministically in Spring Boot inside a read-only transaction (`setRollbackOnly()`).

```mermaid
flowchart TD
    Input["Assistant Request: quick button (operation != null) OR free-text (question)"]
    Own["1. WorkspaceService.requireOwnedWorkspace(wsId, userId)"]

    Input --> Own
    Own --> Branch{"Quick button or Free-text?"}

    Branch -->|"Quick Button (operation != null)"| QuickRL["Rate limit: 30/min per user (Zero Gemini calls)"]
    QuickRL --> ExecSQL

    Branch -->|"Free-text question"| Guard["Enforce InMemoryRateLimiter (5/min user, 50/day user, 10/min global) + PersistentGeminiBudgetService (400/day global)"]
    Guard -->|"Limit exceeded"| Return429["429 Too Many Requests + Retry-After"]
    Guard -->|"Allowed"| CallGemini["HttpGeminiQuestionClassifier -> Gemini API (gemini-3.5-flash-lite, HTTP/1.1, responseSchema JSON)"]
    CallGemini -->|"Missing key / 429 / 5xx / timeout"| Err503["503 Provider Unavailable (Quick buttons remain available)"]
    CallGemini -->|"Valid JSON {operation, language}"| Allowlist["Validate against strict EnumSet allowlist + UNSUPPORTED"]
    Allowlist -->|"UNSUPPORTED (incl. prompt injection)"| Guidance["Return UNSUPPORTED + 5 example prompts"]
    Allowlist -->|"One of 5 Read-Only Operations"| ExecSQL["Execute inside TransactionTemplate readOnly + setRollbackOnly()"]

    ExecSQL --> Op1["TODAY_SALES_AND_COLLECTIONS (OverviewService)"]
    ExecSQL --> Op2["REORDER_STOCK_REVIEW (Stock + Threshold + 7-day IST sales + Supplier link)"]
    ExecSQL --> Op3["OVERDUE_CUSTOMERS (due_date < today, grouped by customerId)"]
    ExecSQL --> Op4["OUTSTANDING_CUSTOMERS (all balance_due > 0, overdue subtotal shown)"]
    ExecSQL --> Op5["TOP_SELLING_PRODUCTS (last 7 IST dates by confirmed units sold)"]
```

---

## 9. Rate Limiting & Persistent Gemini Budget

BizPilot avoids trusting raw `X-Forwarded-For` headers when behind an unverified reverse proxy (`RATE_LIMIT_CLIENT_IP_MODE=PROXY_INDEPENDENT` default), combining atomic in-memory sliding windows, a `Semaphore` protecting BCrypt CPU, and PostgreSQL daily budget persistence.

```mermaid
flowchart LR
    Req["Incoming Request"] --> Mode{"ClientIpResolver Mode"}

    Mode -->|"PROXY_INDEPENDENT (Render default)"| AcctKeys["Account + Global keys (No proxy IP grouping; no spoofable XFF)"]
    Mode -->|"VERIFIED_IP (explicit trusted proxy CIDRs)"| XffWalk["Right-to-left XFF CIDR walk (max 20 hops, 2048 chars)"]

    AcctKeys --> Limiter["InMemoryRateLimiter (ConcurrentHashMap, max 10,000 entries, atomic tryConsumeGroup rollback)"]
    XffWalk --> Limiter

    Limiter -->|"Auth paths"| AuthSem["Auth Semaphore (maxInFlight=2, maxQueued=8, wait=3s) -> BCrypt(12)"]
    Limiter -->|"Free-text Ask BizPilot"| GlobalDB["PersistentGeminiBudgetService (INSERT ... ON CONFLICT DO UPDATE WHERE request_count < 400 RETURNING request_count, America/Los_Angeles reset)"]

    Limiter -->|"Rejected"| Resp429["HTTP 429 + Retry-After + ApiError JSON"]
    GlobalDB -->|"Exhausted"| Resp429
```

---

## 10. Public Demo Isolation & Immutable Snapshot Caching

The `/demo` route (`Patel Stores`) runs on a separate `@Order(1)` Spring Security chain with zero session creation and zero access to PostgreSQL tables or Gemini credentials.

```mermaid
flowchart LR
    Visitor["Anonymous Recruiter (/demo)"] --> Chain1["SecurityFilterChain @Order(1): /api/demo/**"]

    Chain1 -->|"POST / PUT / PATCH / DELETE"| Deny403["403 FORBIDDEN (Demo is read-only)"]
    Chain1 -->|"GET or HEAD (Stateless, NullRequestCache, Zero Set-Cookie)"| Ctrl["DemoController (@Validated, q <= 160 chars, supplierFilter <= 64 chars)"]

    Ctrl --> CacheCheck{"AtomicReference DemoSnapshot matches Clock IST today?"}
    CacheCheck -->|"Cache Hit (same IST date)"| ReturnSnap["Serve frozen DemoSnapshot (List.copyOf / Map.copyOf)"]
    CacheCheck -->|"First request or IST midnight rollover"| Build["Build deterministic Patel Stores dataset relative to Clock -> compareAndSet"]
    Build --> ReturnSnap

    Visitor -.->|"GET /api/workspaces/{anyId}/**" | Chain2["SecurityFilterChain @Order(2) -> 401 UNAUTHORIZED"]
    AuthUser["Authenticated Owner"] -.->|"GET /api/workspaces/00000000-0000-0000-0000-00000000de10/**"| NotFound["404 WORKSPACE_NOT_FOUND"]
```

---

## 11. Docker & Render Deployment Pipeline

`Dockerfile` compiles the Vite React frontend, embeds `dist/` into the executable JAR, extracts Spring Boot layers, and pre-generates an `85 MB` AppCDS archive during build so the free-tier `512 MB / 0.1 vCPU` runtime boots cleanly without external buildpacks.

```mermaid
flowchart LR
    Git["Git Push -> origin/main"] --> S1["Stage 1 (node:22-alpine): npm ci && npm run build -> dist/"]
    S1 --> S2["Stage 2 (maven:3.9.9-temurin-21-alpine): copy dist/ to static/ -> mvn package -> jarmode=tools extract"]
    S2 --> S3["Stage 3 (eclipse-temurin:21-jre-alpine): non-root bizpilot user -> generate AppCDS application.jsa (-Dspring.context.exit=onRefresh)"]
    S3 --> Runtime["Render Free Web Service (512 MB RAM, 0.1 CPU, Singapore) flags: -XX:SharedArchiveFile, -XX:+UseSerialGC, -XX:MaxRAMPercentage=45.0, -Xms64m -Xmx256m"]
    Runtime --> Health["Health check: GET /api/health (200 ok) + Flyway V1-V7 against Neon Free PostgreSQL (TLS)"]
    Runtime --> WarmTLS["ApplicationReadyEvent -> Async SSLContext warmup to generativelanguage.googleapis.com"]
```
