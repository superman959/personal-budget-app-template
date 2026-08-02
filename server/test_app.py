from __future__ import annotations

import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace

from cryptography.fernet import Fernet

from app import create_app
from storage import ConnectionStore


class FakePlaidClient:
    def __init__(self) -> None:
        self.exchange_calls = 0

    def link_token_create(self, _request):
        return SimpleNamespace(link_token="link-sandbox-test")

    def item_public_token_exchange(self, _request):
        self.exchange_calls += 1
        return SimpleNamespace(
            item_id=f"item-{self.exchange_calls}",
            access_token=f"access-sandbox-{self.exchange_calls}",
        )

    def transactions_sync(self, _request):
        class Model:
            def __init__(self, payload):
                self.payload = payload

            def to_dict(self):
                return self.payload

        account = {
            "account_id": "account-1",
            "name": "Checking",
            "mask": "1234",
            "type": "depository",
            "subtype": "checking",
            "balances": {"current": 2500.0, "available": 2400.0, "iso_currency_code": "USD"},
        }
        base = {
            "account_id": "account-1",
            "date": "2026-08-01",
            "authorized_date": "2026-07-31",
            "pending": False,
            "merchant_name": None,
            "original_description": None,
        }
        added = [
            Model(
                {
                    **base,
                    "transaction_id": "purchase-1",
                    "name": "GROCERY SUPERMARKET",
                    "amount": 50.0,
                    "personal_finance_category": {
                        "primary": "GENERAL_MERCHANDISE",
                        "detailed": "GENERAL_MERCHANDISE_SUPERSTORES",
                        "confidence_level": "HIGH",
                    },
                }
            ),
            Model(
                {
                    **base,
                    "transaction_id": "payment-1",
                    "name": "CREDIT CARD PAYMENT",
                    "amount": 3000.0,
                    "personal_finance_category": {
                        "primary": "LOAN_PAYMENTS",
                        "detailed": "LOAN_PAYMENTS_CREDIT_CARD_PAYMENT",
                        "confidence_level": "HIGH",
                    },
                }
            ),
            Model(
                {
                    **base,
                    "transaction_id": "transfer-1",
                    "name": "From Savings",
                    "amount": -1000.0,
                    "personal_finance_category": {
                        "primary": "TRANSFER_IN",
                        "detailed": "TRANSFER_IN_ACCOUNT_TRANSFER",
                        "confidence_level": "HIGH",
                    },
                }
            ),
        ]
        return SimpleNamespace(
            accounts=[Model(account)],
            added=added,
            modified=[],
            removed=[],
            next_cursor="cursor-1",
            has_more=False,
        )


class AppTest(unittest.TestCase):
    def setUp(self) -> None:
        self.temp_directory = tempfile.TemporaryDirectory()
        key = Fernet.generate_key().decode("utf-8")
        store = ConnectionStore(Path(self.temp_directory.name) / "budget.db", key)
        self.store = store
        self.plaid = FakePlaidClient()
        self.app = create_app(plaid_client=self.plaid, store=store).test_client()

    def tearDown(self) -> None:
        self.temp_directory.cleanup()

    def test_link_token_and_connection_flow(self) -> None:
        link_response = self.app.post("/api/link-token")
        self.assertEqual(link_response.status_code, 200)
        self.assertEqual(link_response.get_json()["link_token"], "link-sandbox-test")

        exchange_response = self.app.post(
            "/api/exchange-public-token",
            json={
                "public_token": "public-sandbox-test",
                "institution_id": "ins_126339",
                "institution_name": "Example Bank",
                "accounts": [{"id": "account-1", "name": "Checking", "mask": "1234"}],
            },
        )
        self.assertEqual(exchange_response.status_code, 201)

        connections_response = self.app.get("/api/connections")
        connections = connections_response.get_json()["connections"]
        self.assertEqual(len(connections), 1)
        self.assertEqual(connections[0]["institution_name"], "Example Bank")
        self.assertNotIn("access_token", connections[0])

    def test_duplicate_is_blocked_before_exchange(self) -> None:
        payload = {
            "public_token": "public-sandbox-test",
            "institution_id": "ins_56",
            "institution_name": "Example Card",
            "accounts": [],
        }
        self.assertEqual(self.app.post("/api/exchange-public-token", json=payload).status_code, 201)
        second_response = self.app.post("/api/exchange-public-token", json=payload)
        self.assertEqual(second_response.status_code, 409)
        self.assertEqual(second_response.get_json()["error"], "DUPLICATE_INSTITUTION")
        self.assertEqual(self.plaid.exchange_calls, 1)

    def test_sync_dashboard_excludes_payments_and_transfers(self) -> None:
        self.assertEqual(
            self.app.post(
                "/api/exchange-public-token",
                json={
                    "public_token": "public-sandbox-test",
                    "institution_id": "ins_126339",
                    "institution_name": "Example Bank",
                    "accounts": [{"id": "account-1", "name": "Checking", "type": "depository", "subtype": "checking"}],
                },
            ).status_code,
            201,
        )
        imported = self.app.post(
            "/api/import-legacy",
            json={
                "transactions": [
                    {
                        "source_id": "duplicate-grocery",
                        "date": "2026-07-31",
                        "amount": 50.0,
                        "description": "GROCERY SUPERMARKET",
                        "category": "Groceries",
                        "kind": "expense",
                    }
                ]
            },
        )
        self.assertEqual(imported.get_json()["imported"], 1)
        sync = self.app.post("/api/sync")
        self.assertEqual(sync.status_code, 200)
        self.assertTrue(sync.get_json()["ok"])

        dashboard = self.app.get("/api/dashboard?year=2026&month=7").get_json()
        self.assertEqual(dashboard["spent"], 50.0)
        self.assertEqual(dashboard["transfer_count"], 1)
        self.assertEqual(len(dashboard["card_payments"]), 1)
        self.assertEqual(sync.get_json()["reclassified"], 3)
        self.assertEqual(sync.get_json()["deduplicated"], 1)

    def test_legacy_import_and_user_override(self) -> None:
        response = self.app.post(
            "/api/import-legacy",
            json={
                "transactions": [
                    {
                        "source_id": "jan-expense-1",
                        "date": "2026-01-02",
                        "amount": 30.90,
                        "description": "RESTAURANT PURCHASE",
                        "category": "Dining",
                        "kind": "expense",
                    }
                ]
            },
        )
        self.assertEqual(response.get_json()["imported"], 1)
        transaction = self.app.get("/api/transactions?year=2026&month=1").get_json()["transactions"][0]
        self.assertEqual(transaction["category"], "Dining")
        patched = self.app.patch(
            f"/api/transactions/{transaction['transaction_id']}",
            json={"category": "Entertainment", "kind": "expense"},
        )
        self.assertEqual(patched.status_code, 200)
        updated = self.app.get("/api/transactions?year=2026&month=1").get_json()["transactions"][0]
        self.assertEqual(updated["category"], "Entertainment")


if __name__ == "__main__":
    unittest.main()
