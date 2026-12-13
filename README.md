# BizPilot MVP

Retail shop workspace for Indian SMBs built with **Spring Boot 3.4.5 (Java 21)**, **PostgreSQL 16 + Flyway (V1–V5)**, and **React 19 + Vite**.

---

## Prerequisites

- **Java 21** (JDK 21)
- **Apache Maven 3.9+** (tested with 3.10.0)
- **Node.js 20+** and **npm** (tested with Node 24)
- **Docker** and **Docker Compose** (for PostgreSQL 16)

---

## 1. Environment Setup

Copy the example environment file and replace the placeholder passwords (and optional Gemini key):

```bash
cp .env.example .env
```

### Variables to Set in `.env`

| Variable | Required | Purpose |
| --- | --- | --- |
| `POSTGRES_DB` | Yes | Database name (`bizpilot`) |
| `POSTGRES_USER` | Yes | PostgreSQL user (required by `compose.yaml`) |
| `POSTGRES_PASSWORD` | Yes | PostgreSQL password — **replace `change-me-local-password`** |
| `POSTGRES_PORT` | No | Host port mapped to Postgres (`5432`) |
| `DB_URL` | Yes | JDBC URL (`jdbc:postgresql://localhost:5432/bizpilot`) |
| `DB_USERNAME` | Yes | Must match `POSTGRES_USER` |
| `DB_PASSWORD` | Yes | Must match `POSTGRES_PASSWORD` |
| `SERVER_PORT` | No | Spring Boot port (`8080`) |
| `CORS_ALLOWED_ORIGINS` | No | Allowed frontend origins (`http://localhost:5173,http://127.0.0.1:4173`) |
| `VITE_API_PROXY_TARGET` | No | Vite `/api` proxy target (`http://localhost:8080`) |
| `GEMINI_API_KEY` | Optional | Server-side Gemini Developer API key for free-text **Ask BizPilot** routing (keep out of git/logs) |
| `GEMINI_MODEL` | No | Override Gemini model ID (defaults to `gemini-3.5-flash-lite` in `application.yml`) |

> **Important:** Spring Boot does **not** read `.env` automatically. Always `source .env` into the shell before starting Spring Boot or running Maven tests.

---

## 2. Start PostgreSQL, Spring Boot, and Vite

### Start PostgreSQL

```bash
docker compose up -d
```

Wait until the container is healthy (`docker compose ps` shows `healthy`). Flyway automatically applies migrations `V1` through `V5` on startup.

### Start Spring Boot Backend

Load `.env` into the backend process and start the API on port `8080`:

```bash
set -a && source .env && set +a
mvn -f backend/pom.xml spring-boot:run
```

Or build and run the packaged JAR:

```bash
set -a && source .env && set +a
mvn -f backend/pom.xml package
java -jar backend/target/bizpilot-api-0.1.0.jar
```

### Start Frontend (Vite)

Install dependencies once, then run the dev server (or production preview):

```bash
npm install
npm run dev
```

For a production build and preview on port `4173`:

```bash
npm run build
npm run preview -- --port 4173 --host 127.0.0.1
```

### Open the App

- **Vite dev server**: <http://localhost:5173/workspace>
- **Vite production preview**: <http://127.0.0.1:4173/workspace>

---

## 3. Stop While Preserving Data

1. Stop Vite (`Ctrl+C`) and Spring Boot (`Ctrl+C`).
2. Stop the PostgreSQL container **without** removing its volume (`bizpilot_pgdata`):

```bash
docker compose stop
```

*(Using `docker compose down` without `-v` also preserves `bizpilot_pgdata`. Avoid `docker compose down -v`, which deletes all database data.)*

---

## 4. Ask BizPilot Behaviour

- **Quick questions work without `GEMINI_API_KEY`:** All five quick-question pills work offline from Gemini directly against your workspace database.
- **Free-text questions:** When `GEMINI_API_KEY` is set in the backend environment, free-text prompts call Gemini (`GEMINI_MODEL`, default `gemini-3.5-flash-lite`) **only** to select one of the supported operations and the answer language (`ENGLISH` or Roman-script `HINGLISH`).
- **Authoritative workspace calculations:** Spring Boot always computes all sales, collections, balances, top-selling rankings, reorder candidates, and supplier links from the signed-in workspace's PostgreSQL records using the `Asia/Kolkata` business clock.
- **Example questions:**
  - **Outstanding balance (all unpaid receipts regardless of due date):** `"Who still owes me money?"` / `"Kiska paisa baaki hai?"`
  - **Overdue-only (past due date):** `"Which customers have overdue payments?"` / `"Kin customers ka paisa overdue hai?"`

---

## 5. Tests & Builds

```bash
# Backend integration & unit tests (requires PostgreSQL running and .env loaded)
set -a && source .env && set +a
mvn -f backend/pom.xml test

# Frontend typecheck & production bundle
npm run build
```

---

## 6. Hosted Preview (Single-Origin Docker Deployment)

The multi-stage [Dockerfile](Dockerfile) compiles the React frontend, packages `dist/` into Spring Boot's `classpath:/static/`, and runs the resulting JAR on a single origin (serving `/`, SPA routes `/login`, `/register`, `/setup`, `/workspace`, `/workspaces/{id}`, and `/api/**`). `.dockerignore` excludes `.env` and local secrets from the build context.

### Build the Image

```bash
docker build -t bizpilot-preview:latest .
```

### Run Against PostgreSQL

Pass database, HTTPS cookie, and optional Gemini settings as runtime environment variables (never bake `.env` into the image):

```bash
docker run -d --name bizpilot-app \
  -p 8080:8080 \
  -e DB_URL="jdbc:postgresql://<db-host>:5432/<db-name>" \
  -e DB_USERNAME="<db-user>" \
  -e DB_PASSWORD="<db-password>" \
  -e COOKIE_SECURE="true" \
  -e FORWARD_HEADERS_STRATEGY="framework" \
  -e CORS_ALLOWED_ORIGINS="https://<your-preview-domain>" \
  -e GEMINI_API_KEY="<optional-gemini-api-key>" \
  -e GEMINI_MODEL="gemini-3.5-flash-lite" \
  bizpilot-preview:latest
```

### Hosted Configuration Notes

- **Database connection:** Set `DB_URL`, `DB_USERNAME`, and `DB_PASSWORD` to your managed PostgreSQL 16 instance; Flyway applies `V1`–`V5` automatically on startup.
- **HTTPS session cookies:** Behind a TLS-terminating reverse proxy/load balancer, set `COOKIE_SECURE=true` (marks `BIZPILOT_SESSION` as `Secure`) and keep `FORWARD_HEADERS_STRATEGY=framework` (the default in `application.yml`) so `X-Forwarded-Proto: https` also marks the `XSRF-TOKEN` cookie `Secure`. For plain HTTP local container testing, use `COOKIE_SECURE=false`.
- **Optional server-side Gemini:** Set `GEMINI_API_KEY` (and optionally `GEMINI_MODEL`, default `gemini-3.5-flash-lite`) only in the hosting provider's secret/environment store. Without `GEMINI_API_KEY`, all five **Ask BizPilot** quick questions continue to work.
