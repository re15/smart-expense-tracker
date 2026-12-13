# Architecture notes

## Import pipeline

```mermaid
sequenceDiagram
    participant U as Browser
    participant C as ImportController
    participant S as ImportService
    participant P as CsvStatementParser
    participant FX as FxService
    participant DB as PostgreSQL

    U->>C: POST /api/imports/preview (file)
    C->>P: detect(): separator, headers, date format, decimal style, sample rows
    P-->>U: suggested mapping (user confirms or edits)
    U->>C: POST /api/imports?dryRun=true (file + mapping)
    C->>S: importFile()
    S->>P: parse(): typed rows or row-level errors
    S->>FX: rates(currency → base, all dates). One call per currency
    FX->>DB: stored daily rates?
    FX-->>FX: missing → one Frankfurter time-series request, carry forward, store
    S->>DB: count existing fingerprints (chunks of 1,000)
    S-->>S: occurrence-based duplicate check, categorise, convert
    S-->>U: what would happen (nothing saved)
    U->>C: POST /api/imports (same file)
    S->>DB: one transaction: import_batches row + JDBC batch insert
    S-)S: TransactionsChangedEvent → budget alerts after commit
```

## Duplicate algorithm

```
existing[fp] = number of stored transactions with fingerprint fp
for each valid row, in file order:
    seen[fp] += 1
    if seen[fp] <= existing[fp]: duplicate (skip)
    else: new
```

| Situation | Result |
|---|---|
| Same statement imported twice | second import: all rows skipped |
| Statement for Mar 1–31, then Mar 15 – Apr 15 | only Apr rows (and any genuinely new Mar rows) added |
| Two identical €4.50 coffees on the same day | both kept on first import, both skipped on re-import |
| A third identical coffee appears in a later export | exactly one added |

The *review* page uses a looser test for entries that didn't come from the same file: same type, amount and currency within 3 days, and the same description or merchant keyword. Groups are formed with union-find, and "Not duplicates" hides a group permanently.

## Data model

```mermaid
erDiagram
    USERS ||--o{ CATEGORIES : owns
    USERS ||--o{ CATEGORY_RULES : owns
    USERS ||--o{ TRANSACTIONS : owns
    USERS ||--o{ IMPORT_BATCHES : owns
    USERS ||--o{ BUDGETS : owns
    CATEGORIES ||--o{ CATEGORY_RULES : "keyword →"
    CATEGORIES ||--o{ TRANSACTIONS : classifies
    IMPORT_BATCHES ||--o{ TRANSACTIONS : "created (cascade on undo)"
    BUDGETS ||--o{ BUDGET_ALERTS : "80% / 100%"
    USERS {
        bigint id PK
        varchar base_currency
        boolean email_alerts
    }
    TRANSACTIONS {
        bigint id PK
        date txn_date
        varchar type
        numeric amount
        varchar currency
        numeric fx_rate
        numeric amount_base
        varchar fingerprint
    }
    BUDGETS {
        bigint id PK
        bigint category_id "NULL = overall"
        numeric monthly_limit
    }
    BUDGET_ALERTS {
        bigint budget_id FK
        date month
        int threshold "UNIQUE(budget, month, threshold)"
    }
    FX_RATES {
        date rate_date PK
        varchar base PK
        varchar quote PK
        numeric rate
    }
```

Money is `NUMERIC(14,2)` (never floating point). Each transaction keeps its original amount and currency, the rate used, and the converted amount, so reports never depend on today's rates.
