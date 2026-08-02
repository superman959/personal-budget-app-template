from __future__ import annotations

import json
import os
import sqlite3
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any, Iterable

from cryptography.fernet import Fernet


ROOT = Path(__file__).resolve().parents[1]
DATABASE = ROOT / "server" / ".local" / "budget.db"
SERVER_ENV = ROOT / "server" / ".env"
SECRET_CACHE = ROOT / "worker" / ".provision-secrets.json"
BASE_URL = os.environ.get("BUDGET_API_BASE_URL", "").rstrip("/")


def dotenv(path: Path) -> dict[str, str]:
    values: dict[str, str] = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        value = line.strip()
        if not value or value.startswith("#") or "=" not in value:
            continue
        key, raw = value.split("=", 1)
        values[key.strip()] = raw.strip().strip('"').strip("'")
    return values


def chunks(values: list[dict[str, Any]], size: int = 50) -> Iterable[list[dict[str, Any]]]:
    for index in range(0, len(values), size):
        yield values[index : index + size]


def request(path: str, *, body: dict[str, Any] | None = None, headers: dict[str, str] | None = None) -> dict[str, Any]:
    data = json.dumps(body, separators=(",", ":")).encode("utf-8") if body is not None else None
    outgoing = {"Accept": "application/json", "User-Agent": "PersonalBudgetMigration/1.0", **(headers or {})}
    if data is not None:
        outgoing["Content-Type"] = "application/json"
    call = urllib.request.Request(BASE_URL + path, data=data, headers=outgoing, method="POST" if data is not None else "GET")
    try:
        with urllib.request.urlopen(call, timeout=120) as response:
            return json.loads(response.read().decode("utf-8"))
    except urllib.error.HTTPError as error:
        detail = error.read().decode("utf-8", errors="replace")
        raise RuntimeError(f"Cloud migration request failed ({error.code}): {detail[:500]}") from error


def rows(connection: sqlite3.Connection, query: str) -> list[dict[str, Any]]:
    return [dict(row) for row in connection.execute(query).fetchall()]


def main() -> None:
    if not BASE_URL.startswith("https://"):
        raise RuntimeError("Set BUDGET_API_BASE_URL to your deployed HTTPS Worker URL")
    server = dotenv(SERVER_ENV)
    generated = json.loads(SECRET_CACHE.read_text(encoding="utf-8-sig"))
    cipher = Fernet(server["TOKEN_ENCRYPTION_KEY"].encode("utf-8"))
    migration_headers = {"X-Migration-Token": generated["MIGRATION_TOKEN"]}
    app_headers = {"Authorization": f"Bearer {generated['APP_API_TOKEN']}"}

    connection = sqlite3.connect(DATABASE)
    connection.row_factory = sqlite3.Row
    try:
        connection_rows = rows(
            connection,
            """
            SELECT c.*, s.cursor, s.last_synced_at, s.last_error
            FROM plaid_connections c
            LEFT JOIN plaid_sync_state s ON s.item_id = c.item_id
            ORDER BY c.created_at
            """,
        )
        for row in connection_rows:
            row["access_token"] = cipher.decrypt(row.pop("encrypted_access_token").encode("utf-8")).decode("utf-8")
            row["accounts"] = json.loads(row.pop("accounts_json") or "[]")

        payloads = {
            "connections": connection_rows,
            "accounts": rows(connection, "SELECT * FROM budget_accounts ORDER BY account_id"),
            "transactions": rows(connection, "SELECT * FROM budget_transactions ORDER BY transaction_id"),
            "budgets": rows(connection, "SELECT * FROM monthly_budgets ORDER BY year, month, category"),
        }
    finally:
        connection.close()

    health = request("/health")
    if not health.get("ok"):
        raise RuntimeError("The deployed budget backend is not healthy")

    for kind, values in payloads.items():
        imported = 0
        for batch in chunks(values):
            result = request("/api/admin/import", body={"kind": kind, "rows": batch}, headers=migration_headers)
            imported += int(result.get("imported", 0))
        print(f"{kind}: {imported} records imported")

    request("/api/admin/configure-webhooks", body={}, headers=migration_headers)
    sync = request("/api/sync", body={}, headers=app_headers)
    if not sync.get("ok"):
        raise RuntimeError("Data migrated, but one or more live Plaid syncs failed")
    connected = request("/api/connections", headers=app_headers)
    print(f"verified: {len(connected.get('connections', []))} institutions connected")


if __name__ == "__main__":
    main()
