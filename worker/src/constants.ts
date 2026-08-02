export const EXPENSE_CATEGORIES = [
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
] as const;

export const INCOME_CATEGORIES = [
  "Paycheck",
  "Interest",
  "Peer-to-peer",
  "Freelance",
  "Other",
] as const;

export const ALLOWED_KINDS = new Set([
  "expense",
  "refund",
  "income",
  "transfer",
  "card_payment",
  "ignored",
]);

export const ALLOWED_CATEGORIES = new Set<string>([
  ...EXPENSE_CATEGORIES,
  ...INCOME_CATEGORIES,
  "Transfer",
  "Card payment",
]);
