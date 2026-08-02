from __future__ import annotations

import json
import os
import sqlite3
from datetime import date
from pathlib import Path
from typing import Any

import plaid
from dotenv import load_dotenv
from flask import Flask, jsonify, request
from plaid.api import plaid_api
from plaid.model.country_code import CountryCode
from plaid.model.item_public_token_exchange_request import ItemPublicTokenExchangeRequest
from plaid.model.link_token_create_request import LinkTokenCreateRequest
from plaid.model.link_token_create_request_user import LinkTokenCreateRequestUser
from plaid.model.link_token_transactions import LinkTokenTransactions
from plaid.model.personal_finance_category_version import PersonalFinanceCategoryVersion
from plaid.model.products import Products
from plaid.model.transactions_sync_request import TransactionsSyncRequest
from plaid.model.transactions_sync_request_options import TransactionsSyncRequestOptions

from budgeting import EXPENSE_CATEGORIES, INCOME_CATEGORIES
from storage import ConnectionStore, StoredConnection


SERVER_DIR = Path(__file__).resolve().parent
load_dotenv(SERVER_DIR / ".env")


def _required(name: str) -> str:
    value = os.getenv(name, "").strip()
    if not value or value.startswith("replace_with_"):
        raise RuntimeError(f"{name} is not configured in server/.env")
    return value


def _plaid_host(environment: str) -> str:
    hosts = {"sandbox": plaid.Environment.Sandbox, "production": plaid.Environment.Production}
    try:
        return hosts[environment]
    except KeyError as exc:
        raise RuntimeError("PLAID_ENV must be sandbox or production") from exc


def build_plaid_client(environment: str) -> plaid_api.PlaidApi:
    configuration = plaid.Configuration(
        host=_plaid_host(environment),
        api_key={"clientId": _required("PLAID_CLIENT_ID"), "secret": _required("PLAID_SECRET")},
    )
    return plaid_api.PlaidApi(plaid.ApiClient(configuration))


def _connection_payload(connection: StoredConnection) -> dict[str, Any]:
    return {
        "item_id": connection.item_id,
        "institution_id": connection.institution_id,
        "institution_name": connection.institution_name,
        "accounts": connection.accounts,
        "created_at": connection.created_at,
    }


def _plaid_error_body(exc: plaid.ApiException) -> dict[str, Any]:
    try:
        return json.loads(exc.body or "{}")
    except (json.JSONDecodeError, TypeError):
        return {}


def _plaid_error_payload(exc: plaid.ApiException) -> tuple[dict[str, Any], int]:
    body = _plaid_error_body(exc)
    return (
        {
            "error": body.get("error_code", "PLAID_ERROR"),
            "message": body.get("display_message") or body.get("error_message") or "Plaid request failed",
            "request_id": body.get("request_id"),
        },
        exc.status if isinstance(exc.status, int) and 400 <= exc.status < 600 else 502,
    )


def _model_dict(value: Any) -> dict[str, Any]:
    if isinstance(value, dict):
        return value
    to_dict = getattr(value, "to_dict", None)
    if callable(to_dict):
        return to_dict()
    return dict(vars(value))


def create_app(
    *,
    plaid_client: plaid_api.PlaidApi | None = None,
    store: ConnectionStore | None = None,
) -> Flask:
    app = Flask(__name__)
    environment = os.getenv("PLAID_ENV", "sandbox").strip().lower()
    package_name = os.getenv("ANDROID_PACKAGE_NAME", "com.example.personalbudget").strip()
    client_name = os.getenv("PLAID_CLIENT_NAME", "Personal Budget").strip()
    client_user_id = os.getenv("PLAID_CLIENT_USER_ID", "personal-budget-user").strip()

    if store is None:
        database_path = Path(os.getenv("BUDGET_DB_PATH", SERVER_DIR / ".local" / "budget.db"))
        store = ConnectionStore(database_path, _required("TOKEN_ENCRYPTION_KEY"))

    def get_client() -> plaid_api.PlaidApi:
        return plaid_client or build_plaid_client(environment)

    def sync_connection(connection: StoredConnection) -> dict[str, Any]:
        original_cursor = store.get_sync_cursor(connection.item_id)
        access_token = store.get_access_token(connection.item_id, environment)
        for attempt in range(2):
            cursor = original_cursor
            added_count = 0
            modified_count = 0
            removed_count = 0
            try:
                while True:
                    plaid_request = TransactionsSyncRequest(
                        access_token=access_token,
                        cursor=cursor,
                        count=500,
                        options=TransactionsSyncRequestOptions(
                            include_original_description=True,
                            personal_finance_category_version=PersonalFinanceCategoryVersion("v2"),
                        ),
                    )
                    response = get_client().transactions_sync(plaid_request)
                    accounts = [_model_dict(item) for item in getattr(response, "accounts", [])]
                    if accounts:
                        store.upsert_accounts(connection.item_id, environment, connection.institution_name, accounts)

                    for transaction in getattr(response, "added", []):
                        store.upsert_transaction(
                            item_id=connection.item_id,
                            institution_name=connection.institution_name,
                            transaction=_model_dict(transaction),
                        )
                        added_count += 1
                    for transaction in getattr(response, "modified", []):
                        store.upsert_transaction(
                            item_id=connection.item_id,
                            institution_name=connection.institution_name,
                            transaction=_model_dict(transaction),
                        )
                        modified_count += 1

                    removed_ids = [
                        str(_model_dict(item).get("transaction_id") or "")
                        for item in getattr(response, "removed", [])
                    ]
                    removed_count += store.mark_removed(removed_ids)
                    cursor = str(response.next_cursor)
                    if not response.has_more:
                        break

                store.set_sync_state(connection.item_id, cursor)
                return {
                    "institution_name": connection.institution_name,
                    "added": added_count,
                    "modified": modified_count,
                    "removed": removed_count,
                }
            except plaid.ApiException as exc:
                body = _plaid_error_body(exc)
                if body.get("error_code") == "TRANSACTIONS_SYNC_MUTATION_DURING_PAGINATION" and attempt == 0:
                    continue
                store.set_sync_state(connection.item_id, original_cursor, body.get("error_message") or str(exc))
                raise
        raise RuntimeError("Transaction sync could not complete")

    @app.get("/health")
    def health():
        return jsonify(
            {
                "ok": True,
                "environment": environment,
                "connected_count": len(store.list(environment)),
                "android_package_name": package_name,
            }
        )

    @app.get("/api/connections")
    def list_connections():
        return jsonify(
            {
                "environment": environment,
                "connections": [_connection_payload(item) for item in store.list(environment)],
            }
        )

    @app.get("/api/accounts")
    def list_accounts():
        return jsonify({"accounts": store.list_accounts(environment)})

    @app.post("/api/link-token")
    def create_link_token():
        try:
            plaid_request = LinkTokenCreateRequest(
                products=[Products("transactions")],
                client_name=client_name,
                country_codes=[CountryCode("US")],
                language="en",
                user=LinkTokenCreateRequestUser(client_user_id=client_user_id),
                android_package_name=package_name,
                transactions=LinkTokenTransactions(days_requested=730),
            )
            response = get_client().link_token_create(plaid_request)
            return jsonify({"link_token": response.link_token})
        except plaid.ApiException as exc:
            payload, status = _plaid_error_payload(exc)
            return jsonify(payload), status
        except RuntimeError as exc:
            return jsonify({"error": "SERVER_NOT_CONFIGURED", "message": str(exc)}), 503

    @app.post("/api/exchange-public-token")
    def exchange_public_token():
        body = request.get_json(silent=True) or {}
        public_token = str(body.get("public_token", "")).strip()
        institution_id = str(body.get("institution_id", "")).strip()
        institution_name = str(body.get("institution_name", "")).strip()
        accounts = body.get("accounts", [])
        if not public_token or not institution_id or not institution_name:
            return jsonify({"error": "INVALID_REQUEST", "message": "public_token, institution_id, and institution_name are required"}), 400
        if not isinstance(accounts, list):
            return jsonify({"error": "INVALID_REQUEST", "message": "accounts must be a list"}), 400
        if store.has_institution(environment, institution_id):
            return jsonify({"error": "DUPLICATE_INSTITUTION", "message": f"{institution_name} is already connected. Use update mode instead of linking it again."}), 409

        try:
            response = get_client().item_public_token_exchange(ItemPublicTokenExchangeRequest(public_token=public_token))
            connection = store.save(
                item_id=response.item_id,
                environment=environment,
                institution_id=institution_id,
                institution_name=institution_name,
                access_token=response.access_token,
                accounts=accounts,
            )
            return jsonify({"connection": _connection_payload(connection)}), 201
        except sqlite3.IntegrityError:
            return jsonify({"error": "DUPLICATE_INSTITUTION", "message": f"{institution_name} is already connected."}), 409
        except plaid.ApiException as exc:
            payload, status = _plaid_error_payload(exc)
            return jsonify(payload), status
        except RuntimeError as exc:
            return jsonify({"error": "SERVER_NOT_CONFIGURED", "message": str(exc)}), 503

    @app.post("/api/sync")
    def sync_transactions():
        results = []
        errors = []
        for connection in store.list(environment):
            try:
                results.append(sync_connection(connection))
            except plaid.ApiException as exc:
                payload, _ = _plaid_error_payload(exc)
                errors.append({"institution_name": connection.institution_name, **payload})
            except Exception as exc:  # keep one institution from blocking the others
                errors.append({"institution_name": connection.institution_name, "error": "SYNC_ERROR", "message": str(exc)})
        reclassified = store.reclassify_plaid_transactions()
        deduplicated = store.deduplicate_legacy_transactions()
        return jsonify(
            {
                "ok": not errors,
                "results": results,
                "errors": errors,
                "reclassified": reclassified,
                "deduplicated": deduplicated,
            }
        )

    @app.get("/api/dashboard")
    def dashboard():
        today = date.today()
        year = request.args.get("year", today.year, type=int)
        month = request.args.get("month", today.month, type=int)
        if not 1 <= month <= 12:
            return jsonify({"error": "INVALID_REQUEST", "message": "month must be 1-12"}), 400
        return jsonify(store.dashboard(year=year, month=month, environment=environment))

    @app.get("/api/transactions")
    def transactions():
        today = date.today()
        year = request.args.get("year", today.year, type=int)
        month = request.args.get("month", today.month, type=int)
        filter_name = request.args.get("filter", "all")
        limit = request.args.get("limit", 300, type=int)
        return jsonify(
            {
                "transactions": store.list_transactions(
                    year=year,
                    month=month,
                    filter_name=filter_name,
                    limit=limit,
                )
            }
        )

    @app.patch("/api/transactions/<transaction_id>")
    def update_transaction(transaction_id: str):
        body = request.get_json(silent=True) or {}
        category = body.get("category")
        kind = body.get("kind")
        if category is not None and str(category) not in set(EXPENSE_CATEGORIES + INCOME_CATEGORIES + ["Transfer", "Card payment"]):
            return jsonify({"error": "INVALID_REQUEST", "message": "Unknown category"}), 400
        try:
            updated = store.set_override(
                transaction_id,
                category=str(category) if category is not None else None,
                kind=str(kind) if kind is not None else None,
                note=str(body["note"]) if body.get("note") is not None else None,
            )
        except ValueError as exc:
            return jsonify({"error": "INVALID_REQUEST", "message": str(exc)}), 400
        if not updated:
            return jsonify({"error": "NOT_FOUND", "message": "Transaction not found"}), 404
        return jsonify({"ok": True})

    @app.put("/api/budgets")
    def update_budget():
        body = request.get_json(silent=True) or {}
        try:
            store.set_budget(
                int(body.get("year")),
                int(body.get("month")),
                str(body.get("category") or ""),
                float(body.get("planned_amount")),
            )
        except (TypeError, ValueError) as exc:
            return jsonify({"error": "INVALID_REQUEST", "message": str(exc)}), 400
        return jsonify({"ok": True})

    @app.post("/api/budgets/import")
    def import_budgets():
        body = request.get_json(silent=True) or {}
        rows = body.get("budgets") or []
        try:
            count = store.replace_budgets(rows)
        except (KeyError, TypeError, ValueError) as exc:
            return jsonify({"error": "INVALID_REQUEST", "message": str(exc)}), 400
        return jsonify({"imported": count})

    @app.post("/api/import-legacy")
    def import_legacy():
        body = request.get_json(silent=True) or {}
        transactions = body.get("transactions") or []
        if not isinstance(transactions, list):
            return jsonify({"error": "INVALID_REQUEST", "message": "transactions must be a list"}), 400
        return jsonify({"imported": store.import_legacy(transactions)})

    return app


if __name__ == "__main__":
    application = create_app()
    application.run(
        host=os.getenv("SERVER_HOST", "127.0.0.1"),
        port=int(os.getenv("SERVER_PORT", "8787")),
        debug=False,
    )
