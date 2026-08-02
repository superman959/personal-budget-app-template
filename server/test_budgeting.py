from __future__ import annotations

import unittest

from budgeting import classify_transaction, counted_expense


def transaction(
    name: str,
    amount: float,
    *,
    primary: str = "OTHER",
    detailed: str = "OTHER_OTHER",
    confidence: str = "HIGH",
) -> dict:
    return {
        "name": name,
        "amount": amount,
        "personal_finance_category": {
            "primary": primary,
            "detailed": detailed,
            "confidence_level": confidence,
        },
    }


class BudgetingRulesTest(unittest.TestCase):
    def test_credit_card_payments_never_count_as_spending(self) -> None:
        for name, amount in [
            ("CREDIT CARD PAYMENT", 1111.11),
            ("AUTOMATIC PAYMENT - THANK", -1111.11),
            ("CARD PAYMENT RECEIVED", 450.00),
            ("AUTOPAY PAYMENT - THANK YOU", -450.00),
        ]:
            result = classify_transaction(
                transaction(
                    name,
                    amount,
                    primary="LOAN_PAYMENTS",
                    detailed="LOAN_PAYMENTS_CREDIT_CARD_PAYMENT",
                ),
                {"type": "credit" if amount < 0 else "depository"},
            )
            self.assertEqual(result.kind, "card_payment")
            self.assertEqual(counted_expense(result.kind, amount), 0)

    def test_checking_and_savings_moves_are_neutral(self) -> None:
        outgoing = classify_transaction(
            transaction(
                "To Checking",
                1000,
                primary="TRANSFER_OUT",
                detailed="TRANSFER_OUT_ACCOUNT_TRANSFER",
            ),
            {"type": "depository"},
        )
        incoming = classify_transaction(
            transaction(
                "From Savings",
                -1000,
                primary="TRANSFER_IN",
                detailed="TRANSFER_IN_ACCOUNT_TRANSFER",
            ),
            {"type": "depository"},
        )
        self.assertEqual(outgoing.kind, "transfer")
        self.assertEqual(incoming.kind, "transfer")

    def test_mortgage_auto_and_investing_still_count(self) -> None:
        mortgage = classify_transaction(
            transaction("MORTGAGE PAYMENT", 1500, primary="LOAN_PAYMENTS", detailed="LOAN_PAYMENTS_MORTGAGE_PAYMENT"),
            {"type": "depository"},
        )
        auto = classify_transaction(
            transaction("AUTO LOAN", 525, primary="LOAN_PAYMENTS", detailed="LOAN_PAYMENTS_CAR_PAYMENT"),
            {"type": "depository"},
        )
        investment = classify_transaction(
            transaction("BROKERAGE CONTRIBUTION", 500, primary="TRANSFER_OUT", detailed="TRANSFER_OUT_INVESTMENT_AND_RETIREMENT_FUNDS"),
            {"type": "depository"},
        )
        self.assertEqual((mortgage.kind, mortgage.category), ("expense", "Housing/Utilities"))
        self.assertEqual((auto.kind, auto.category), ("expense", "Transportation"))
        self.assertEqual((investment.kind, investment.category), ("expense", "Savings/Investments"))

    def test_auto_payment_and_insurance_are_transportation(self) -> None:
        cases = [
            transaction("AUTO LOAN", 525, primary="LOAN_PAYMENTS", detailed="LOAN_PAYMENTS_CAR_PAYMENT"),
            transaction("CAR INSURANCE", 150, primary="GENERAL_SERVICES", detailed="GENERAL_SERVICES_INSURANCE"),
        ]
        for value in cases:
            with self.subTest(description=value["name"]):
                result = classify_transaction(value, {"type": "depository"})
                self.assertEqual((result.kind, result.category), ("expense", "Transportation"))

    def test_refund_reduces_the_original_category(self) -> None:
        purchase = classify_transaction(transaction("ONLINE MARKETPLACE", 40), {"type": "credit"})
        refund = classify_transaction(transaction("ONLINE MARKETPLACE", -15), {"type": "credit"})
        self.assertEqual((purchase.kind, purchase.category), ("expense", "Shopping"))
        self.assertEqual((refund.kind, refund.category), ("refund", "Shopping"))
        self.assertEqual(counted_expense(purchase.kind, 40) + counted_expense(refund.kind, -15), 25)

    def test_ambiguous_payment_apps_are_counted_but_reviewable(self) -> None:
        result = classify_transaction(
            transaction("PAYMENT APP", 10.24, primary="TRANSFER_OUT", detailed="TRANSFER_OUT_TRANSFER_OUT_FROM_APPS", confidence="LOW"),
            {"type": "depository"},
        )
        self.assertEqual(result.kind, "expense")
        self.assertTrue(result.needs_review)
        self.assertEqual(counted_expense(result.kind, 10.24, pending=True), 10.24)

    def test_common_merchants_and_refunds_keep_their_real_category(self) -> None:
        cases = [
            ("NEIGHBORHOOD SUPERMARKET", -32.50, "Groceries"),
            ("CAR INSURANCE", -700.00, "Transportation"),
            ("NEIGHBORHOOD CAFE", 13.69, "Dining"),
        ]
        for name, amount, expected in cases:
            with self.subTest(name=name):
                result = classify_transaction(transaction(name, amount), {"type": "credit" if amount < 0 else "depository"})
                self.assertEqual(result.category, expected)


if __name__ == "__main__":
    unittest.main()
