CREATE TABLE users (
    id              BIGSERIAL PRIMARY KEY,
    email           VARCHAR(255) NOT NULL UNIQUE,
    password_hash   VARCHAR(100) NOT NULL,
    display_name    VARCHAR(100) NOT NULL,
    base_currency   VARCHAR(3)      NOT NULL DEFAULT 'EUR',
    email_alerts    BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE categories (
    id          BIGSERIAL PRIMARY KEY,
    owner_id    BIGINT       NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    name        VARCHAR(60)  NOT NULL,
    kind        VARCHAR(10)  NOT NULL CHECK (kind IN ('EXPENSE', 'INCOME')),
    icon        VARCHAR(16)  NOT NULL DEFAULT '🏷️',
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_categories_owner_name ON categories (owner_id, kind, lower(name));

-- "If the description contains <keyword>, use <category>". The longest matching keyword wins.
CREATE TABLE category_rules (
    id           BIGSERIAL PRIMARY KEY,
    owner_id     BIGINT       NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    category_id  BIGINT       NOT NULL REFERENCES categories (id) ON DELETE CASCADE,
    keyword      VARCHAR(100) NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ux_rules_owner_keyword UNIQUE (owner_id, keyword)
);

CREATE TABLE import_batches (
    id           BIGSERIAL PRIMARY KEY,
    owner_id     BIGINT       NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    file_name    VARCHAR(255) NOT NULL,
    total_rows   INT          NOT NULL,
    imported     INT          NOT NULL,
    duplicates   INT          NOT NULL,
    failed       INT          NOT NULL,
    categorized  INT          NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE transactions (
    id                   BIGSERIAL PRIMARY KEY,
    owner_id             BIGINT         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    category_id          BIGINT         REFERENCES categories (id) ON DELETE SET NULL,
    import_batch_id      BIGINT         REFERENCES import_batches (id) ON DELETE CASCADE,
    txn_date             DATE           NOT NULL,
    description          VARCHAR(255)   NOT NULL,
    type                 VARCHAR(10)    NOT NULL CHECK (type IN ('EXPENSE', 'INCOME')),
    amount               NUMERIC(14, 2) NOT NULL CHECK (amount > 0),
    currency             VARCHAR(3)        NOT NULL,
    fx_rate              NUMERIC(18, 8) NOT NULL,
    amount_base          NUMERIC(14, 2) NOT NULL,
    notes                VARCHAR(500),
    fingerprint          VARCHAR(64)    NOT NULL,
    duplicate_dismissed  BOOLEAN        NOT NULL DEFAULT FALSE,
    created_at           TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ    NOT NULL DEFAULT now()
);
CREATE INDEX ix_transactions_owner_date ON transactions (owner_id, txn_date DESC);
CREATE INDEX ix_transactions_owner_fingerprint ON transactions (owner_id, fingerprint);
CREATE INDEX ix_transactions_category ON transactions (category_id);

-- Monthly limit in the user's base currency. category_id NULL = overall budget for all spending.
CREATE TABLE budgets (
    id            BIGSERIAL PRIMARY KEY,
    owner_id      BIGINT         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    category_id   BIGINT         REFERENCES categories (id) ON DELETE CASCADE,
    monthly_limit NUMERIC(14, 2) NOT NULL CHECK (monthly_limit > 0),
    created_at    TIMESTAMPTZ    NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_budgets_owner_category ON budgets (owner_id, COALESCE(category_id, 0));

-- One row per (budget, month, threshold) crossed: makes alerting idempotent across retries and instances.
CREATE TABLE budget_alerts (
    id          BIGSERIAL PRIMARY KEY,
    budget_id   BIGINT         NOT NULL REFERENCES budgets (id) ON DELETE CASCADE,
    owner_id    BIGINT         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    month       DATE           NOT NULL,
    threshold   INT            NOT NULL,
    spent       NUMERIC(14, 2) NOT NULL,
    monthly_limit NUMERIC(14, 2) NOT NULL,
    emailed     BOOLEAN        NOT NULL DEFAULT FALSE,
    read        BOOLEAN        NOT NULL DEFAULT FALSE,
    created_at  TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CONSTRAINT ux_budget_alerts UNIQUE (budget_id, month, threshold)
);
CREATE INDEX ix_budget_alerts_owner ON budget_alerts (owner_id, created_at DESC);

-- Exchange rates cached locally: historical rates never change, so each (date, pair) is fetched once.
CREATE TABLE fx_rates (
    rate_date  DATE           NOT NULL,
    base       VARCHAR(3)        NOT NULL,
    quote      VARCHAR(3)        NOT NULL,
    rate       NUMERIC(18, 8) NOT NULL,
    PRIMARY KEY (base, quote, rate_date)
);
