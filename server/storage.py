from __future__ import annotations

import hashlib
import json
import sqlite3
from calendar import monthrange
from contextlib import contextmanager
from dataclasses import dataclass
from datetime import date, datetime, timezone
from pathlib import Path
from typing import Any, Iterable

from cryptography.fernet import Fernet, InvalidToken

from budgeting import (
    DEFAULT_MONTHLY_BUDGETS,
    EXPENSE_CATEGORIES,
    INCOME_CATEGORIES,
    classify_transaction,
    counted_expense,
    counted_income,
    normalize_description,
)


def _utc_now() -> str:
    return datetime.now(timezone.utc).isoformat()


@dataclass(frozen=True)
class StoredConnection:
    item_id: str
    environment: str
    institution_id: str
    institution_name: str
    accounts: list[dict[str, Any]]
    created_at: str


class ConnectionStore:
    """Encrypted Plaid token vault plus the local personal-budget ledger."""

    def __init__(self, database_path: Path, encryption_key: str) -> None:
        database_path.parent.mkdir(parents=True, exist_ok=True)
        self.database_path = database_path
        try:
            self._cipher = Fernet(encryption_key.encode("utf-8"))
        except (TypeError, ValueError) as exc:
            raise ValueError("TOKEN_ENCRYPTION_KEY is not a valid Fernet key") from exc
        self._initialize()

    def _connect(self) -> sqlite3.Connection:
        connection = sqlite3.connect(self.database_path)
        connection.row_factory = sqlite3.Row
        connection.execute("PRAGMA foreign_keys = ON")
        connection.execute("PRAGMA busy_timeout = 5000")
        return connection

    @contextmanager
    def _session(self):
        connection = self._connect()
        try:
            yield connection
            connection.commit()
        except Exception:
            connection.rollback()
            raise
        finally:
            connection.close()

    def _initialize(self) -> None:
        with self._session() as connection:
            connection.execute("PRAGMA journal_mode = WAL")
            connection.executescript(
                """
                CREATE TABLE IF NOT EXISTS plaid_connections (
                    item_id TEXT PRIMARY KEY,
                    environment TEXT NOT NULL,
                    institution_id TEXT NOT NULL,
                    institution_name TEXT NOT NULL,
                    encrypted_access_token TEXT NOT NULL,
                    accounts_json TEXT NOT NULL,
                    created_at TEXT NOT NULL,
                    UNIQUE(environment, institution_id)
                );

                CREATE TABLE IF NOT EXISTS plaid_sync_state (
                    item_id TEXT PRIMARY KEY,
                    cursor TEXT NOT NULL DEFAULT '',
                    last_synced_at TEXT,
                    last_error TEXT,
                    FOREIGN KEY(item_id) REFERENCES plaid_connections(item_id)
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
                """
            )
            now = _utc_now()
            current_year = date.today().year
            for month in range(1, 13):
                for category, amount in DEFAULT_MONTHLY_BUDGETS.items():
                    connection.execute(
                        """
                        INSERT OR IGNORE INTO monthly_budgets
                            (year, month, category, planned_amount, updated_at)
                        VALUES (?, ?, ?, ?, ?)
                        """,
                        (current_year, month, category, amount, now),
                    )

    def has_institution(self, environment: str, institution_id: str) -> bool:
        with self._session() as connection:
            row = connection.execute(
                "SELECT 1 FROM plaid_connections WHERE environment = ? AND institution_id = ? LIMIT 1",
                (environment, institution_id),
            ).fetchone()
        return row is not None

    def save(
        self,
        *,
        item_id: str,
        environment: str,
        institution_id: str,
        institution_name: str,
        access_token: str,
        accounts: list[dict[str, Any]],
    ) -> StoredConnection:
        created_at = _utc_now()
        encrypted_token = self._cipher.encrypt(access_token.encode("utf-8")).decode("utf-8")
        accounts_json = json.dumps(accounts, separators=(",", ":"))
        with self._session() as connection:
            connection.execute(
                """
                INSERT INTO plaid_connections (
                    item_id, environment, institution_id, institution_name,
                    encrypted_access_token, accounts_json, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    item_id,
                    environment,
                    institution_id,
                    institution_name,
                    encrypted_token,
                    accounts_json,
                    created_at,
                ),
            )
            connection.execute(
                "INSERT OR IGNORE INTO plaid_sync_state (item_id, cursor) VALUES (?, '')",
                (item_id,),
            )
        self.upsert_accounts(item_id, environment, institution_name, accounts)
        return StoredConnection(item_id, environment, institution_id, institution_name, accounts, created_at)

    def list(self, environment: str) -> list[StoredConnection]:
        with self._session() as connection:
            rows = connection.execute(
                """
                SELECT item_id, environment, institution_id, institution_name, accounts_json, created_at
                FROM plaid_connections
                WHERE environment = ?
                ORDER BY created_at ASC
                """,
                (environment,),
            ).fetchall()
        return [
            StoredConnection(
                item_id=row["item_id"],
                environment=row["environment"],
                institution_id=row["institution_id"],
                institution_name=row["institution_name"],
                accounts=json.loads(row["accounts_json"]),
                created_at=row["created_at"],
            )
            for row in rows
        ]

    def get_access_token(self, item_id: str, environment: str) -> str:
        with self._session() as connection:
            row = connection.execute(
                "SELECT encrypted_access_token FROM plaid_connections WHERE item_id = ? AND environment = ?",
                (item_id, environment),
            ).fetchone()
        if row is None:
            raise KeyError(item_id)
        try:
            return self._cipher.decrypt(row["encrypted_access_token"].encode("utf-8")).decode("utf-8")
        except InvalidToken as exc:
            raise ValueError("Stored access token cannot be decrypted with this key") from exc

    def get_sync_cursor(self, item_id: str) -> str:
        with self._session() as connection:
            row = connection.execute(
                "SELECT cursor FROM plaid_sync_state WHERE item_id = ?",
                (item_id,),
            ).fetchone()
        return str(row["cursor"]) if row else ""

    def set_sync_state(self, item_id: str, cursor: str, error: str | None = None) -> None:
        with self._session() as connection:
            connection.execute(
                """
                INSERT INTO plaid_sync_state (item_id, cursor, last_synced_at, last_error)
                VALUES (?, ?, ?, ?)
                ON CONFLICT(item_id) DO UPDATE SET
                    cursor = excluded.cursor,
                    last_synced_at = excluded.last_synced_at,
                    last_error = excluded.last_error
                """,
                (item_id, cursor, _utc_now(), error),
            )

    def upsert_accounts(
        self,
        item_id: str,
        environment: str,
        institution_name: str,
        accounts: Iterable[dict[str, Any]],
    ) -> None:
        now = _utc_now()
        with self._session() as connection:
            for account in accounts:
                account_id = str(account.get("account_id") or account.get("id") or "").strip()
                if not account_id:
                    continue
                balances = account.get("balances") or {}
                connection.execute(
                    """
                    INSERT INTO budget_accounts (
                        account_id, item_id, environment, institution_name, name,
                        official_name, mask, type, subtype, current_balance,
                        available_balance, iso_currency_code, updated_at
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT(account_id) DO UPDATE SET
                        item_id = excluded.item_id,
                        environment = excluded.environment,
                        institution_name = excluded.institution_name,
                        name = excluded.name,
                        official_name = excluded.official_name,
                        mask = excluded.mask,
                        type = excluded.type,
                        subtype = excluded.subtype,
                        current_balance = COALESCE(excluded.current_balance, budget_accounts.current_balance),
                        available_balance = COALESCE(excluded.available_balance, budget_accounts.available_balance),
                        iso_currency_code = COALESCE(excluded.iso_currency_code, budget_accounts.iso_currency_code),
                        updated_at = excluded.updated_at
                    """,
                    (
                        account_id,
                        item_id,
                        environment,
                        institution_name,
                        str(account.get("name") or "Account"),
                        account.get("official_name"),
                        account.get("mask"),
                        str(account.get("type") or ""),
                        str(account.get("subtype") or ""),
                        balances.get("current"),
                        balances.get("available"),
                        balances.get("iso_currency_code"),
                        now,
                    ),
                )

    def _account_for(self, account_id: str | None) -> dict[str, Any]:
        if not account_id:
            return {}
        with self._session() as connection:
            row = connection.execute(
                "SELECT * FROM budget_accounts WHERE account_id = ?",
                (account_id,),
            ).fetchone()
        return dict(row) if row else {}

    def upsert_transaction(
        self,
        *,
        item_id: str,
        institution_name: str,
        transaction: dict[str, Any],
    ) -> None:
        transaction_id = str(transaction.get("transaction_id") or "").strip()
        if not transaction_id:
            return
        account_id = str(transaction.get("account_id") or "") or None
        account = self._account_for(account_id)
        classification = classify_transaction(transaction, account)
        pfc = transaction.get("personal_finance_category") or {}
        # Budget by the day the purchase was authorized whenever Plaid supplies it.
        # The posted date can lag by a weekend and put a purchase in the wrong month.
        posted_date = str(transaction.get("authorized_date") or transaction.get("date") or "")
        if not posted_date:
            return
        now = _utc_now()
        pending_id = transaction.get("pending_transaction_id")
        with self._session() as connection:
            connection.execute(
                """
                INSERT INTO budget_transactions (
                    transaction_id, source, item_id, account_id, institution_name,
                    account_name, posted_date, authorized_date, amount, description,
                    merchant_name, original_description, pfc_primary, pfc_detailed,
                    confidence, pending, pending_transaction_id, removed,
                    automatic_kind, automatic_category, automatic_exclude_reason,
                    automatic_needs_review, created_at, updated_at
                ) VALUES (?, 'plaid', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(transaction_id) DO UPDATE SET
                    item_id = excluded.item_id,
                    account_id = excluded.account_id,
                    institution_name = excluded.institution_name,
                    account_name = excluded.account_name,
                    posted_date = excluded.posted_date,
                    authorized_date = excluded.authorized_date,
                    amount = excluded.amount,
                    description = excluded.description,
                    merchant_name = excluded.merchant_name,
                    original_description = excluded.original_description,
                    pfc_primary = excluded.pfc_primary,
                    pfc_detailed = excluded.pfc_detailed,
                    confidence = excluded.confidence,
                    pending = excluded.pending,
                    pending_transaction_id = excluded.pending_transaction_id,
                    removed = 0,
                    automatic_kind = excluded.automatic_kind,
                    automatic_category = excluded.automatic_category,
                    automatic_exclude_reason = excluded.automatic_exclude_reason,
                    automatic_needs_review = excluded.automatic_needs_review,
                    updated_at = excluded.updated_at
                """,
                (
                    transaction_id,
                    item_id,
                    account_id,
                    institution_name,
                    account.get("name"),
                    posted_date,
                    str(transaction.get("authorized_date") or "") or None,
                    float(transaction.get("amount") or 0),
                    str(transaction.get("name") or transaction.get("merchant_name") or "Transaction"),
                    transaction.get("merchant_name"),
                    transaction.get("original_description"),
                    pfc.get("primary"),
                    pfc.get("detailed"),
                    pfc.get("confidence_level"),
                    1 if transaction.get("pending") else 0,
                    pending_id,
                    classification.kind,
                    classification.category,
                    classification.exclude_reason,
                    1 if classification.needs_review else 0,
                    now,
                    now,
                ),
            )
            if pending_id:
                connection.execute(
                    "UPDATE budget_transactions SET removed = 1, updated_at = ? WHERE transaction_id = ?",
                    (now, str(pending_id)),
                )

    def reclassify_plaid_transactions(self) -> int:
        """Apply the current rules to stored Plaid rows without erasing user overrides."""
        now = _utc_now()
        updated = 0
        with self._session() as connection:
            rows = connection.execute(
                """
                SELECT tx.*, account.type AS account_type, account.subtype AS account_subtype
                FROM budget_transactions AS tx
                LEFT JOIN budget_accounts AS account ON account.account_id = tx.account_id
                WHERE tx.source = 'plaid'
                """
            ).fetchall()
            for row in rows:
                transaction = {
                    "name": row["description"],
                    "merchant_name": row["merchant_name"],
                    "original_description": row["original_description"],
                    "amount": row["amount"],
                    "pfc_primary": row["pfc_primary"],
                    "pfc_detailed": row["pfc_detailed"],
                    "confidence": row["confidence"],
                }
                account = {
                    "type": row["account_type"] or "",
                    "subtype": row["account_subtype"] or "",
                }
                classification = classify_transaction(transaction, account)
                budget_date = row["authorized_date"] or row["posted_date"]
                connection.execute(
                    """
                    UPDATE budget_transactions
                    SET posted_date = ?, automatic_kind = ?, automatic_category = ?,
                        automatic_exclude_reason = ?, automatic_needs_review = ?, updated_at = ?
                    WHERE transaction_id = ?
                    """,
                    (
                        budget_date,
                        classification.kind,
                        classification.category,
                        classification.exclude_reason,
                        1 if classification.needs_review else 0,
                        now,
                        row["transaction_id"],
                    ),
                )
                updated += 1
        return updated

    def deduplicate_legacy_transactions(self) -> int:
        """Ignore spreadsheet backfill rows that are also present in Plaid."""
        with self._session() as connection:
            legacy_rows = connection.execute(
                """
                SELECT * FROM budget_transactions
                WHERE source = 'legacy_sheet' AND removed = 0
                  AND user_kind IS NULL AND user_category IS NULL
                  AND automatic_kind != 'ignored'
                """
            ).fetchall()
            plaid_rows = connection.execute(
                """
                SELECT * FROM budget_transactions
                WHERE source = 'plaid' AND removed = 0
                """
            ).fetchall()

            ignored = 0
            now = _utc_now()
            for legacy in legacy_rows:
                legacy_date = date.fromisoformat(legacy["posted_date"])
                legacy_tokens = {
                    token
                    for token in normalize_description(legacy["description"]).split()
                    if len(token) >= 4
                }
                for plaid_row in plaid_rows:
                    if abs(float(legacy["amount"]) - float(plaid_row["amount"])) > 0.001:
                        continue
                    if legacy["automatic_category"] != plaid_row["automatic_category"]:
                        continue
                    if abs((legacy_date - date.fromisoformat(plaid_row["posted_date"])).days) > 3:
                        continue
                    plaid_description = plaid_row["merchant_name"] or plaid_row["description"]
                    plaid_tokens = {
                        token
                        for token in normalize_description(plaid_description).split()
                        if len(token) >= 4
                    }
                    if not legacy_tokens.intersection(plaid_tokens):
                        continue
                    connection.execute(
                        """
                        UPDATE budget_transactions
                        SET automatic_kind = 'ignored',
                            automatic_exclude_reason = 'Duplicate of Plaid transaction',
                            automatic_needs_review = 0,
                            updated_at = ?
                        WHERE transaction_id = ?
                        """,
                        (now, legacy["transaction_id"]),
                    )
                    ignored += 1
                    break
        return ignored

    def mark_removed(self, transaction_ids: Iterable[str]) -> int:
        ids = [str(value) for value in transaction_ids if value]
        if not ids:
            return 0
        now = _utc_now()
        with self._session() as connection:
            count = 0
            for transaction_id in ids:
                count += connection.execute(
                    "UPDATE budget_transactions SET removed = 1, updated_at = ? WHERE transaction_id = ?",
                    (now, transaction_id),
                ).rowcount
        return count

    def import_legacy(self, transactions: Iterable[dict[str, Any]]) -> int:
        now = _utc_now()
        count = 0
        with self._session() as connection:
            for index, transaction in enumerate(transactions):
                source_key = str(transaction.get("source_id") or index)
                raw_key = "|".join(
                    [
                        str(transaction.get("date") or ""),
                        str(transaction.get("amount") or ""),
                        str(transaction.get("description") or ""),
                        str(transaction.get("category") or ""),
                        str(transaction.get("kind") or ""),
                        source_key,
                    ]
                )
                transaction_id = "legacy-" + hashlib.sha256(raw_key.encode("utf-8")).hexdigest()[:32]
                kind = str(transaction.get("kind") or "expense")
                category = str(transaction.get("category") or "Other")
                cursor = connection.execute(
                    """
                    INSERT OR IGNORE INTO budget_transactions (
                        transaction_id, source, institution_name, posted_date, amount,
                        description, automatic_kind, automatic_category,
                        automatic_needs_review, created_at, updated_at
                    ) VALUES (?, 'legacy_sheet', 'Imported budget spreadsheet', ?, ?, ?, ?, ?, 0, ?, ?)
                    """,
                    (
                        transaction_id,
                        str(transaction.get("date") or ""),
                        float(transaction.get("amount") or 0),
                        str(transaction.get("description") or "Historical transaction"),
                        kind,
                        category,
                        now,
                        now,
                    ),
                )
                count += cursor.rowcount
        return count

    def set_override(
        self,
        transaction_id: str,
        *,
        category: str | None = None,
        kind: str | None = None,
        note: str | None = None,
    ) -> bool:
        allowed_kinds = {"expense", "refund", "income", "transfer", "card_payment", "ignored"}
        if kind is not None and kind not in allowed_kinds:
            raise ValueError("Unsupported transaction kind")
        with self._session() as connection:
            current = connection.execute(
                "SELECT transaction_id FROM budget_transactions WHERE transaction_id = ?",
                (transaction_id,),
            ).fetchone()
            if not current:
                return False
            connection.execute(
                """
                UPDATE budget_transactions
                SET user_category = COALESCE(?, user_category),
                    user_kind = COALESCE(?, user_kind),
                    user_note = COALESCE(?, user_note),
                    updated_at = ?
                WHERE transaction_id = ?
                """,
                (category, kind, note, _utc_now(), transaction_id),
            )
        return True

    @staticmethod
    def _transaction_payload(row: sqlite3.Row) -> dict[str, Any]:
        kind = row["user_kind"] or row["automatic_kind"]
        category = row["user_category"] or row["automatic_category"]
        pending = bool(row["pending"])
        removed = bool(row["removed"])
        amount = float(row["amount"])
        needs_review = bool(row["automatic_needs_review"]) and not (row["user_kind"] or row["user_category"])
        return {
            "transaction_id": row["transaction_id"],
            "source": row["source"],
            "institution_name": row["institution_name"],
            "account_name": row["account_name"],
            "date": row["posted_date"],
            "amount": amount,
            "description": row["merchant_name"] or row["description"],
            "original_description": row["original_description"],
            "kind": kind,
            "category": category,
            "pending": pending,
            "removed": removed,
            "needs_review": needs_review,
            "exclude_reason": row["automatic_exclude_reason"],
            "counted_expense": counted_expense(kind, amount, pending=pending, removed=removed),
            "counted_income": counted_income(kind, amount, pending=pending, removed=removed),
            "user_overridden": bool(row["user_kind"] or row["user_category"]),
        }

    def list_transactions(
        self,
        *,
        year: int | None = None,
        month: int | None = None,
        filter_name: str = "all",
        limit: int = 300,
    ) -> list[dict[str, Any]]:
        clauses = ["removed = 0"]
        params: list[Any] = []
        if year is not None:
            clauses.append("substr(posted_date, 1, 4) = ?")
            params.append(f"{year:04d}")
        if month is not None:
            clauses.append("substr(posted_date, 6, 2) = ?")
            params.append(f"{month:02d}")
        params.append(max(1, min(limit, 5000)))
        with self._session() as connection:
            rows = connection.execute(
                f"""
                SELECT * FROM budget_transactions
                WHERE {' AND '.join(clauses)}
                ORDER BY posted_date DESC, created_at DESC
                LIMIT ?
                """,
                params,
            ).fetchall()
        payloads = [self._transaction_payload(row) for row in rows]
        if filter_name == "review":
            return [item for item in payloads if item["needs_review"] and not item["pending"]]
        if filter_name == "spending":
            return [item for item in payloads if item["kind"] in {"expense", "refund"}]
        if filter_name == "income":
            return [item for item in payloads if item["kind"] == "income"]
        if filter_name in {"excluded", "transfers"}:
            return [item for item in payloads if item["kind"] in {"transfer", "card_payment", "ignored"}]
        return payloads

    def list_accounts(self, environment: str) -> list[dict[str, Any]]:
        with self._session() as connection:
            rows = connection.execute(
                """
                SELECT account_id, institution_name, name, mask, type, subtype,
                       current_balance, available_balance, iso_currency_code, updated_at
                FROM budget_accounts
                WHERE environment = ?
                ORDER BY institution_name, name
                """,
                (environment,),
            ).fetchall()
        return [dict(row) for row in rows]

    def get_budgets(self, year: int, month: int) -> dict[str, float]:
        with self._session() as connection:
            rows = connection.execute(
                "SELECT category, planned_amount FROM monthly_budgets WHERE year = ? AND month = ?",
                (year, month),
            ).fetchall()
        return {row["category"]: float(row["planned_amount"]) for row in rows}

    def set_budget(self, year: int, month: int, category: str, planned_amount: float) -> None:
        if category not in EXPENSE_CATEGORIES:
            raise ValueError("Unknown budget category")
        if not 1 <= month <= 12 or planned_amount < 0:
            raise ValueError("Invalid month or planned amount")
        with self._session() as connection:
            connection.execute(
                """
                INSERT INTO monthly_budgets (year, month, category, planned_amount, updated_at)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT(year, month, category) DO UPDATE SET
                    planned_amount = excluded.planned_amount,
                    updated_at = excluded.updated_at
                """,
                (year, month, category, float(planned_amount), _utc_now()),
            )

    def replace_budgets(self, rows: Iterable[dict[str, Any]]) -> int:
        count = 0
        for row in rows:
            self.set_budget(
                int(row["year"]),
                int(row["month"]),
                str(row["category"]),
                float(row.get("planned_amount") or 0),
            )
            count += 1
        return count

    def dashboard(self, *, year: int, month: int, environment: str) -> dict[str, Any]:
        month_transactions = self.list_transactions(year=year, month=month, limit=5000)
        year_transactions = self.list_transactions(year=year, limit=5000)
        budgets = self.get_budgets(year, month)

        category_spend: dict[str, float] = {}
        for transaction in month_transactions:
            amount = float(transaction["counted_expense"])
            if amount:
                category_spend[transaction["category"]] = category_spend.get(transaction["category"], 0.0) + amount

        categories = []
        for category in EXPENSE_CATEGORIES:
            planned = float(budgets.get(category, 0))
            spent = round(category_spend.get(category, 0.0), 2)
            categories.append(
                {
                    "category": category,
                    "planned": round(planned, 2),
                    "spent": spent,
                    "remaining": round(planned - spent, 2),
                    "progress": round(spent / planned, 4) if planned > 0 else (1.0 if spent > 0 else 0.0),
                }
            )

        month_spent = round(sum(float(item["counted_expense"]) for item in month_transactions), 2)
        month_income = round(sum(float(item["counted_income"]) for item in month_transactions), 2)
        planned_total = round(sum(budgets.values()), 2)
        remaining = round(planned_total - month_spent, 2)
        today = date.today()
        if (year, month) < (today.year, today.month):
            days_remaining = 0
        elif (year, month) == (today.year, today.month):
            days_remaining = monthrange(year, month)[1] - today.day + 1
        else:
            days_remaining = monthrange(year, month)[1]
        safe_today = round(max(remaining, 0) / max(days_remaining, 1), 2) if days_remaining else 0.0

        monthly = []
        for value in range(1, 13):
            txs = [item for item in year_transactions if int(item["date"][5:7]) == value]
            monthly.append(
                {
                    "month": value,
                    "spent": round(sum(float(item["counted_expense"]) for item in txs), 2),
                    "income": round(sum(float(item["counted_income"]) for item in txs), 2),
                }
            )

        with self._session() as connection:
            sync_row = connection.execute(
                "SELECT MAX(last_synced_at) AS value FROM plaid_sync_state"
            ).fetchone()

        return {
            "year": year,
            "month": month,
            "planned": planned_total,
            "spent": month_spent,
            "remaining": remaining,
            "income": month_income,
            "net": round(month_income - month_spent, 2),
            "safe_to_spend_today": safe_today,
            "days_remaining": days_remaining,
            "year_spent": round(sum(float(item["counted_expense"]) for item in year_transactions), 2),
            "year_income": round(sum(float(item["counted_income"]) for item in year_transactions), 2),
            "review_count": sum(1 for item in month_transactions if item["needs_review"] and not item["pending"]),
            "pending_count": sum(1 for item in month_transactions if item["pending"]),
            "transfer_count": sum(1 for item in month_transactions if item["kind"] == "transfer"),
            "categories": categories,
            "monthly": monthly,
            "recent_transactions": month_transactions[:12],
            "card_payments": [item for item in month_transactions if item["kind"] == "card_payment"][:5],
            "accounts": self.list_accounts(environment),
            "last_synced_at": sync_row["value"] if sync_row else None,
            "expense_categories": EXPENSE_CATEGORIES,
            "income_categories": INCOME_CATEGORIES,
        }
