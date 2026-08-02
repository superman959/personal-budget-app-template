CREATE TABLE IF NOT EXISTS plaid_connections (
    item_id TEXT PRIMARY KEY,
    environment TEXT NOT NULL,
    institution_id TEXT NOT NULL,
    institution_name TEXT NOT NULL,
    encrypted_access_token TEXT NOT NULL,
    accounts_json TEXT NOT NULL DEFAULT '[]',
    cursor TEXT NOT NULL DEFAULT '',
    last_synced_at TEXT,
    last_error TEXT,
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL,
    UNIQUE(environment, institution_id)
);

CREATE TABLE IF NOT EXISTS budget_accounts (
    account_id TEXT PRIMARY KEY,
    item_id TEXT,
    environment TEXT NOT NULL,
    institution_name TEXT NOT NULL,
    name TEXT NOT NULL,
    official_name TEXT,
    mask TEXT,
    type TEXT,
    subtype TEXT,
    current_balance REAL,
    available_balance REAL,
    iso_currency_code TEXT,
    updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS budget_transactions (
    transaction_id TEXT PRIMARY KEY,
    source TEXT NOT NULL,
    item_id TEXT,
    account_id TEXT,
    institution_name TEXT NOT NULL,
    account_name TEXT,
    posted_date TEXT NOT NULL,
    authorized_date TEXT,
    amount REAL NOT NULL,
    description TEXT NOT NULL,
    merchant_name TEXT,
    original_description TEXT,
    pfc_primary TEXT,
    pfc_detailed TEXT,
    confidence TEXT,
    pending INTEGER NOT NULL DEFAULT 0,
    pending_transaction_id TEXT,
    removed INTEGER NOT NULL DEFAULT 0,
    automatic_kind TEXT NOT NULL,
    automatic_category TEXT NOT NULL,
    automatic_exclude_reason TEXT,
    automatic_needs_review INTEGER NOT NULL DEFAULT 0,
    user_kind TEXT,
    user_category TEXT,
    user_note TEXT,
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_budget_transactions_date
    ON budget_transactions(posted_date DESC);
CREATE INDEX IF NOT EXISTS idx_budget_transactions_account
    ON budget_transactions(account_id, posted_date DESC);
CREATE INDEX IF NOT EXISTS idx_budget_transactions_review
    ON budget_transactions(automatic_needs_review, posted_date DESC);

CREATE TABLE IF NOT EXISTS monthly_budgets (
    year INTEGER NOT NULL,
    month INTEGER NOT NULL,
    category TEXT NOT NULL,
    planned_amount REAL NOT NULL,
    updated_at TEXT NOT NULL,
    PRIMARY KEY(year, month, category)
);

CREATE TABLE IF NOT EXISTS subscription_overrides (
    subscription_key TEXT PRIMARY KEY,
    display_name TEXT,
    cadence_days INTEGER,
    next_renewal_date TEXT,
    hidden INTEGER NOT NULL DEFAULT 0,
    confirmed INTEGER NOT NULL DEFAULT 0,
    updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS sync_locks (
    lock_name TEXT PRIMARY KEY,
    expires_at TEXT NOT NULL
);
