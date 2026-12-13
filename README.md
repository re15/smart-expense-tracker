# ▮▮ Smart Expense Tracker

![CI](https://github.com/re15/smart-expense-tracker/actions/workflows/ci.yml/badge.svg)
![Java](https://img.shields.io/badge/Java-17-orange)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.5-6DB33F)
![React](https://img.shields.io/badge/React-19-61DAFB)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16-336791)

A personal finance app built around your bank's CSV export. Upload the file: columns, date format and number style are detected, transactions are **categorised by rules that learn from your corrections**, rows you've already imported are **skipped**, and foreign currencies are **converted at the rate of the transaction's own date**. Monthly budgets send alerts at 80% and 100% and forecast your month-end spending.

**🔗 Live demo:** _add your deployed URL here_ · log in with **`demo@expensetracker.dev` / `demo1234`** or click *Try the demo account* (12 months of synthetic data)

![Overview](docs/screenshots/02-dashboard.png)

| CSV import: detected columns, dry run, row-level errors | Budgets with alerts and month-end forecast |
|---|---|
| ![Import](docs/screenshots/09-import-preview.png) | ![Budgets](docs/screenshots/05-budgets.png) |
| **Fix a category once, and a rule handles the rest** | **Duplicate review** |
| ![Rule offer](docs/screenshots/03-transactions-rule-offer.png) | ![Duplicates](docs/screenshots/07-duplicates.png) |

---

## Features

- **Transactions:** add, edit, delete, search, filter by date, category and type, bulk re-categorise or delete, and export to CSV
- **CSV bank import**
  - Auto-detects `,` `;` tab and `|` separators, 10 date formats (and warns when `03/04` is ambiguous), decimal commas (`1.234,56`), and debit/credit columns versus a single signed amount
  - Handles `(12.50)`, `12.50-` and `DR`/`CR` amounts, UTF-8 or Windows-1252 files, and a BOM
  - **Dry run** shows exactly what will happen before anything is saved
  - Bad rows are reported by row number and don't fail the whole file
  - **Undo** any import
- **Auto-categorisation:** about 120 starter keyword rules. Correct one transaction and the app offers *"Always put 'bvg ticket' in Transport?"*, creating a rule and applying it to similar uncategorised transactions.
- **Duplicate detection**
  - Re-importing a statement adds nothing, yet two identical coffees on the same day are both kept (see below)
  - A review page groups likely duplicates: same amount within 3 days and the same merchant
- **Budgets:** monthly limits per category or overall, with **alerts at 80% and 100%** shown in-app and sent by email (optional SMTP), plus a **month-end forecast**
- **Multi-currency:** 30+ currencies at European Central Bank rates via the free [Frankfurter API](https://frankfurter.dev), a currency converter, and switching your main currency re-converts all history
- **Reports:** monthly summary with comparison to last month, spending by category, and 12 months of income vs spending
- Swagger UI for the whole API

## Engineering highlights

| Concern | How it's handled |
|---|---|
| **Duplicate-safe imports** | Each row gets a SHA-256 fingerprint of date, direction, amount, currency and normalised description. The importer **counts occurrences**: the *n*-th identical row in a file is a duplicate only if at least *n* such rows already exist. Re-imports and overlapping statements add only new rows, while genuinely repeated purchases are kept. |
| **Exchange rates: few calls, correct history** | Rates are stored per calendar day in PostgreSQL. A 5,000-row import makes **one API call per foreign currency** (a single time-series request covering the whole date range), not one per row. Weekends and ECB holidays carry the last published rate forward. Past rates are cached permanently, and today's isn't stored because it may not be published yet. |
| **Resilient integration** | Timeouts, one retry with back-off on 5xx and network errors, no retry on 4xx, and HTML or invalid-JSON responses detected. If one currency's rates are unavailable during an import, **only that currency's rows fail**. Single requests return a clean 503 with a ProblemDetail body. A cached currency list (with a built-in fallback) keeps sign-up working when the API is down. |
| **Exactly-once budget alerts** | Alerts are checked right **after commit** (`@TransactionalEventListener` + `@Async`) and hourly as a safety net. Each (budget, month, threshold) is inserted with `ON CONFLICT DO NOTHING RETURNING id` on a unique key, so racing triggers or several instances can't send an alert twice. |
| **Forecasts that cope with lumpy spending** | "Expected by month end" = spent so far + what you **usually** spend in the remaining days, averaged over the last 3 months. Rent paid on the 1st isn't projected again, unlike a straight-line pace (which is the fallback when there's no history). |
| **Fast, atomic imports** | Parse, validate and convert, then a single JDBC **batch insert** inside one transaction, so an import is all-or-nothing. Undo is one cascading delete. |
| **Rule matching** | Keywords match whole words on a normalised description (so `bp` doesn't match `bpay`), and the longest keyword wins (`amazon prime` beats `amazon`). An income rule never lands on an expense. |
| **Reporting in SQL** | `FILTER` aggregates, `generate_series` to fill empty months, window functions for category shares, and `IS NOT DISTINCT FROM` to compare uncategorised totals with last month. |
| **Security** | Stateless JWT, BCrypt, per-user ownership on every query (404 for others' data), 5 MB upload limit, and CSV export protected against spreadsheet formula injection (`=`, `+`, `-`, `@`). |
| **Testing** | 50 tests: CSV parser (UK, German and credit-card formats, 10 amount styles, row errors), categoriser, FX client against **MockWebServer** (retry, 4xx, HTML, timeout), budget maths, and **Testcontainers PostgreSQL** integration tests for import, re-import, dry run, undo, partial FX outage, reports, alert idempotency, ownership and base-currency switching. |

## Architecture

```mermaid
flowchart LR
    UI[React SPA] -->|JWT| API[REST controllers]
    API --> IS[ImportService]
    API --> TS[TransactionService]
    API --> BS[BudgetService]
    API --> RS[ReportService<br/>SQL aggregates]
    IS --> P[CsvStatementParser<br/>pure]
    IS --> C[Categorizer<br/>pure]
    IS --> FX[FxService]
    TS --> C
    TS --> FX
    FX -->|cache miss| FC[FxClient] --> F[(Frankfurter / ECB)]
    FX --> DB[(PostgreSQL)]
    IS -->|batch insert| DB
    TS --> DB
    TS -. TransactionsChangedEvent .-> AL[BudgetAlertService<br/>after commit, async + hourly]
    IS -. event .-> AL
    AL --> DB
    AL --> M[SMTP email]
```

See [docs/architecture.md](docs/architecture.md) for the import pipeline, the duplicate algorithm and the data model.

## Tech stack

**Backend:** Java 17 · Spring Boot 3.5 (Web, Data JPA with Specifications, JDBC, Security / OAuth2 Resource Server, Validation, Mail, Cache, Scheduling, Async) · `RestClient` · Apache Commons CSV · Caffeine · PostgreSQL · Flyway · springdoc-openapi
**Frontend:** React 19 · Vite · React Router · Recharts
**Testing:** JUnit 5 · Mockito · AssertJ · OkHttp MockWebServer · Testcontainers
**DevOps:** Docker · docker-compose · GitHub Actions · Render + Neon (free tiers)

## Run it locally

**Docker:** `docker compose up --build`, then open http://localhost:8092

**Without Docker** (Java 17, Node 20+, PostgreSQL 14+):

```bash
psql -d postgres -c "CREATE ROLE travel LOGIN PASSWORD 'travel';"   # skip if it exists
psql -d postgres -c "CREATE DATABASE expense_tracker OWNER travel;"

cd backend && ./gradlew bootRun           # API on http://localhost:8092
cd frontend && npm install && npm run dev   # UI on http://localhost:5175
```

Sample files to try the importer are in [`frontend/public/samples`](frontend/public/samples): a UK bank export with debit and credit columns, a German export with semicolons and decimal commas, and a credit-card export in USD and GBP (tick *Positive amounts are spending*).

### Configuration

| Variable | Purpose | Default |
|---|---|---|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | PostgreSQL | local `expense_tracker` |
| `JWT_SECRET` | JWT signing key (≥ 32 chars) | dev-only value |
| `FX_API_URL` | Exchange-rate API (Frankfurter: free, no key) | `https://api.frankfurter.dev` |
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD` | SMTP for budget alert emails. Off when `MAIL_HOST` is empty, and alerts still show in the app | — |
| `ALERT_FROM_ADDRESS` | Sender address | `budgets@expensetracker.local` |
| `BUDGET_ALERT_CRON` | Safety-net budget check | hourly |
| `DEMO_DATA_ENABLED` | Seed the demo account | `true` |

**Free email alerts:** with a Gmail account, create an [app password](https://myaccount.google.com/apppasswords) and set `MAIL_HOST=smtp.gmail.com`, `MAIL_USERNAME=you@gmail.com`, `MAIL_PASSWORD=<app password>`.

## Tests

```bash
cd backend
./gradlew test    # integration tests use Testcontainers when Docker is available
TEST_DB_URL=jdbc:postgresql://localhost:5432/expense_tracker_test ./gradlew test   # or a local DB
```

## API overview (full docs at `/swagger-ui.html`)

| Method | Endpoint | Description |
|---|---|---|
| POST | `/api/auth/register`, `/api/auth/login` | Get a JWT (default categories and rules are created) |
| PATCH | `/api/auth/me` | Name, main currency (re-converts history), email alerts |
| GET/POST | `/api/transactions` | Search with filters and totals / create |
| PUT/DELETE | `/api/transactions/{id}` | Update / delete |
| PATCH | `/api/transactions/{id}/category` | Re-categorise, optionally remembering it as a rule |
| POST | `/api/transactions/bulk` | Categorise or delete many |
| GET | `/api/transactions/duplicates` | Groups of likely duplicates |
| GET | `/api/transactions/export` | Filtered CSV download |
| POST | `/api/imports/preview` | Detect columns and formats |
| POST | `/api/imports?dryRun=` | Import a CSV with a column mapping |
| GET/DELETE | `/api/imports`, `/api/imports/{id}` | History / undo |
| GET/POST/DELETE | `/api/categories`, `/api/rules`, `/api/rules/apply` | Categories and keyword rules |
| GET/POST/PUT/DELETE | `/api/budgets` | Budgets with spending and forecast |
| GET/POST | `/api/alerts`, `/api/alerts/read` | Budget alerts |
| GET | `/api/reports/summary`, `/monthly`, `/categories` | Reports |
| GET | `/api/currencies`, `/api/fx/convert` | Currencies and conversion |

## Deploying for free

Same steps as [Smart Travel Planner](https://github.com/re15/smart-travel-planner#deploy-for-free): Neon PostgreSQL plus Render using [`render.yaml`](render.yaml). Free Render instances sleep when idle; the hourly budget check simply resumes on the next request.

## Possible next steps

- Open Banking sync (e.g. GoCardless Bank Account Data) instead of CSV files
- Recurring-payment detection and subscription insights
- Split transactions and shared expenses

All demo data is synthetic. No real bank data is included.
