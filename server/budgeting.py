from __future__ import annotations

import re
from dataclasses import dataclass
from typing import Any


EXPENSE_CATEGORIES = [
    "Groceries",
    "Dining",
    "Housing/Utilities",
    "Transportation",
    "Health",
    "Personal",
    "Entertainment",
    "Business",
    "Travel",
    "Shopping",
    "Subscriptions",
    "Education",
    "Home",
    "Giving",
    "Savings/Investments",
    "Family",
    "Childcare",
    "Other",
]

INCOME_CATEGORIES = ["Paycheck", "Interest", "Peer-to-peer", "Freelance", "Other"]

# A shared template must not encode another person's financial plan.
DEFAULT_MONTHLY_BUDGETS = {category: 0.0 for category in EXPENSE_CATEGORIES}


@dataclass(frozen=True)
class Classification:
    kind: str
    category: str
    exclude_reason: str | None = None
    needs_review: bool = False


def normalize_description(value: str | None) -> str:
    normalized = re.sub(r"[^a-z0-9]+", " ", (value or "").lower())
    return re.sub(r"\s+", " ", normalized).strip()


def _matches(description: str, pattern: str) -> bool:
    return re.search(pattern, description, re.IGNORECASE) is not None


CARD_PAYMENT_PATTERN = (
    r"(^|\b)(automatic payment|autopay payment|mobile payment|payment thank you|"
    r"credit card payment|card payment|payment received|"
    r"statement payment)(\b|$)"
)

INTERNAL_TRANSFER_PATTERN = (
    r"^(to|from) (joint )?(checking|savings)( |$)|"
    r"^(to|from) .* vault( |$)|"
    r"\binternal transfer\b|\baccount transfer\b"
)

INVESTMENT_PATTERN = r"\b(investment|brokerage|retirement|401k|ira|securities|crypto exchange)\b"


MERCHANT_RULES: list[tuple[str, str]] = [
    ("Groceries", r"\bgrocery|\bgroceries|\bsupermarket|\bfood market\b"),
    ("Dining", r"\brestaurant|\bdining|\bcafe|\bcoffee|\btakeout|\bdelivery|\bpizza|\bbakery|\bdiner|\bgrill\b"),
    ("Housing/Utilities", r"\brent\b|\bmortgage|\belectric|\bpower bill|\bwater bill|\bhoa\b|\binternet|\butility|\bcable|\btrash|\bsewer|\bphone bill"),
    ("Transportation", r"\bgas\b|\bfuel|\brideshare|\btaxi|\bauto|\bvehicle|\bparking|\btoll|\bcar wash|\bcar insurance"),
    ("Health", r"\bdoctor|\bmedical|\bhealth|\bpharmacy|\bdental|\bdentist|\bhospital|\bclinic|\burgent care"),
    ("Personal", r"\bclothing|\bshoes|\bhaircut|\bsalon|\bspa\b|\bcosmetic|\bbeauty|\bhygiene|\bgrooming|\bjewelry"),
    ("Entertainment", r"\bmovie|\btheatre|\bcinema|\bconcert|\bentertainment|\bgame|\bfestival|\bticket|\bbowling|\bzoo\b|\bmuseum"),
    ("Business", r"\bbusiness|\boffice|\bprinter|\bshipping|\bpostage|\bconference|\bprofessional|\bconsulting"),
    ("Travel", r"\bflight|\bhotel|\bmotel|\bvacation|\btravel|\blodging|\bbooking|\bresort|\bairline"),
    ("Savings/Investments", INVESTMENT_PATTERN),
    ("Subscriptions", r"\bsubscription|\bmembership|\bstreaming|\brecurring service"),
    ("Education", r"\btuition|\bcourse|\bclass|\bschool|\beducation|\buniversity|\bcollege|\bstudent|\btextbook|\bcampus"),
    ("Home", r"\bfurniture|\bdecor|\bappliance|\bhome improvement|\bgarden|\blawn|\bhardware"),
    ("Giving", r"\bdonation|\bcharity|\bnonprofit|\bgiving"),
    ("Family", r"\bfamily activity|\bfamily expense"),
    ("Childcare", r"\bchildcare|\bdaycare|\binfant|\bdiaper|\bformula|\bstroller|\bcrib|\bnursery"),
    ("Shopping", r"\bshopping|\bretail|\bdepartment store|\bonline marketplace"),
]


def _category_from_description(description: str, pfc_primary: str, pfc_detailed: str) -> str:
    for category, pattern in MERCHANT_RULES:
        if _matches(description, pattern):
            return category

    detailed = pfc_detailed.upper()
    primary = pfc_primary.upper()
    if "GROCERIES" in detailed:
        return "Groceries"
    if primary == "FOOD_AND_DRINK":
        return "Dining"
    if primary == "RENT_AND_UTILITIES":
        return "Housing/Utilities"
    if primary == "TRANSPORTATION":
        return "Transportation"
    if primary == "TRAVEL":
        return "Travel"
    if primary == "MEDICAL":
        return "Health"
    if primary == "ENTERTAINMENT":
        return "Entertainment"
    if primary in {"GENERAL_MERCHANDISE", "HOME_IMPROVEMENT"}:
        return "Shopping"
    if primary == "PERSONAL_CARE":
        return "Personal"
    if detailed in {"LOAN_PAYMENTS_CAR_PAYMENT", "GENERAL_SERVICES_INSURANCE"}:
        return "Transportation"
    return "Other"


def _income_category(description: str, pfc_detailed: str) -> str:
    if _matches(description, r"\bpaycheck|\bsalary|\bwages|\bpayroll"):
        return "Paycheck"
    if "INTEREST" in pfc_detailed.upper() or _matches(description, r"interest earned|\bdividend"):
        return "Interest"
    if _matches(description, r"\bpeer payment|\bpayment app|\bperson to person"):
        return "Peer-to-peer"
    if _matches(description, r"\bfreelance|\bcontract payment"):
        return "Freelance"
    return "Other"


def classify_transaction(transaction: dict[str, Any], account: dict[str, Any] | None = None) -> Classification:
    account = account or {}
    amount = float(transaction.get("amount") or 0)
    description = normalize_description(
        transaction.get("merchant_name")
        or transaction.get("original_description")
        or transaction.get("name")
    )
    pfc = transaction.get("personal_finance_category") or {}
    pfc_primary = str(pfc.get("primary") or transaction.get("pfc_primary") or "")
    pfc_detailed = str(pfc.get("detailed") or transaction.get("pfc_detailed") or "")
    confidence = str(pfc.get("confidence_level") or transaction.get("confidence") or "")
    account_type = str(account.get("type") or transaction.get("account_type") or "").lower()

    if pfc_detailed.upper() == "LOAN_PAYMENTS_CREDIT_CARD_PAYMENT" or _matches(description, CARD_PAYMENT_PATTERN):
        return Classification("card_payment", "Card payment", "Credit-card payoff; purchases are counted instead", False)

    if _matches(description, INVESTMENT_PATTERN):
        return Classification("expense" if amount >= 0 else "refund", "Savings/Investments", None, False)

    if (
        _matches(description, INTERNAL_TRANSFER_PATTERN)
        or pfc_detailed.upper() in {"TRANSFER_IN_ACCOUNT_TRANSFER", "TRANSFER_OUT_ACCOUNT_TRANSFER", "TRANSFER_OUT_SAVINGS"}
        and _matches(description, r"checking|savings|vault")
    ):
        return Classification("transfer", "Transfer", "Movement between your own accounts", False)

    if amount < 0:
        is_income = account_type != "credit" and (
            pfc_primary.upper() in {"INCOME", "TRANSFER_IN"}
            or _matches(description, r"paycheck|salary|payroll|interest earned|mobile check deposit|peer payment|payment app|person to person")
        )
        if is_income:
            category = _income_category(description, pfc_detailed)
            review = category == "Other"
            return Classification("income", category, None, review)
        category = _category_from_description(description, pfc_primary, pfc_detailed)
        return Classification("refund", category, None, category == "Other")

    category = _category_from_description(description, pfc_primary, pfc_detailed)
    ambiguous_app = _matches(description, r"^(payment app|peer payment|person to person)$")
    needs_review = category == "Other" or ambiguous_app
    return Classification("expense", category, None, needs_review)


def counted_expense(kind: str, amount: float, *, pending: bool = False, removed: bool = False) -> float:
    # Pending purchases/refunds reserve the budget immediately. Plaid later removes
    # the pending row when the final posted row arrives, so this does not double count.
    if removed:
        return 0.0
    if kind == "expense":
        return amount
    if kind == "refund":
        return amount
    return 0.0


def counted_income(kind: str, amount: float, *, pending: bool = False, removed: bool = False) -> float:
    if pending or removed or kind != "income":
        return 0.0
    return abs(amount)
