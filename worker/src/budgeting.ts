export type Classification = {
  kind: string;
  category: string;
  excludeReason: string | null;
  needsReview: boolean;
};

type TransactionLike = Record<string, unknown>;
type AccountLike = Record<string, unknown>;

export function normalizeDescription(value: unknown): string {
  return String(value ?? "")
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, " ")
    .replace(/\s+/g, " ")
    .trim();
}

const cardPayment = /(^|\b)(automatic payment|autopay payment|mobile payment|payment thank you|credit card payment|card payment|payment received|statement payment)(\b|$)/i;
const internalTransfer = /^(to|from) (joint )?(checking|savings)( |$)|^(to|from) .* vault( |$)|\binternal transfer\b|\baccount transfer\b/i;
const investment = /\b(investment|brokerage|retirement|401k|ira|securities|crypto exchange)\b/i;

const merchantRules: Array<[string, RegExp]> = [
  ["Groceries", /\bgrocery|\bgroceries|\bsupermarket|\bfood market\b/i],
  ["Dining", /\brestaurant|\bdining|\bcafe|\bcoffee|\btakeout|\bdelivery|\bpizza|\bbakery|\bdiner|\bgrill\b/i],
  ["Housing/Utilities", /\brent\b|\bmortgage|\belectric|\bpower bill|\bwater bill|\bhoa\b|\binternet|\butility|\bcable|\btrash|\bsewer|\bphone bill/i],
  ["Transportation", /\bgas\b|\bfuel|\brideshare|\btaxi|\bauto|\bvehicle|\bparking|\btoll|\bcar wash|\bcar insurance/i],
  ["Health", /\bdoctor|\bmedical|\bhealth|\bpharmacy|\bdental|\bdentist|\bhospital|\bclinic|\burgent care/i],
  ["Personal", /\bclothing|\bshoes|\bhaircut|\bsalon|\bspa\b|\bcosmetic|\bbeauty|\bhygiene|\bgrooming|\bjewelry/i],
  ["Entertainment", /\bmovie|\btheatre|\bcinema|\bconcert|\bentertainment|\bgame|\bfestival|\bticket|\bbowling|\bzoo\b|\bmuseum/i],
  ["Business", /\bbusiness|\boffice|\bprinter|\bshipping|\bpostage|\bconference|\bprofessional|\bconsulting/i],
  ["Travel", /\bflight|\bhotel|\bmotel|\bvacation|\btravel|\blodging|\bbooking|\bresort|\bairline/i],
  ["Savings/Investments", investment],
  ["Subscriptions", /\bsubscription|\bmembership|\bstreaming|\brecurring service/i],
  ["Education", /\btuition|\bcourse|\bclass|\bschool|\beducation|\buniversity|\bcollege|\bstudent|\btextbook|\bcampus/i],
  ["Home", /\bfurniture|\bdecor|\bappliance|\bhome improvement|\bgarden|\blawn|\bhardware/i],
  ["Giving", /\bdonation|\bcharity|\bnonprofit|\bgiving/i],
  ["Family", /\bfamily activity|\bfamily expense/i],
  ["Childcare", /\bchildcare|\bdaycare|\binfant|\bdiaper|\bformula|\bstroller|\bcrib|\bnursery/i],
  ["Shopping", /\bshopping|\bretail|\bdepartment store|\bonline marketplace/i],
];

function categoryFromDescription(description: string, primary: string, detailed: string): string {
  for (const [category, pattern] of merchantRules) {
    if (pattern.test(description)) return category;
  }
  const p = primary.toUpperCase();
  const d = detailed.toUpperCase();
  if (d.includes("GROCERIES")) return "Groceries";
  if (p === "FOOD_AND_DRINK") return "Dining";
  if (p === "RENT_AND_UTILITIES") return "Housing/Utilities";
  if (p === "TRANSPORTATION") return "Transportation";
  if (p === "TRAVEL") return "Travel";
  if (p === "MEDICAL") return "Health";
  if (p === "ENTERTAINMENT") return "Entertainment";
  if (["GENERAL_MERCHANDISE", "HOME_IMPROVEMENT"].includes(p)) return "Shopping";
  if (p === "PERSONAL_CARE") return "Personal";
  if (["LOAN_PAYMENTS_CAR_PAYMENT", "GENERAL_SERVICES_INSURANCE"].includes(d)) return "Transportation";
  return "Other";
}

function incomeCategory(description: string, detailed: string): string {
  if (/\bpaycheck|\bsalary|\bwages|\bpayroll/i.test(description)) return "Paycheck";
  if (detailed.toUpperCase().includes("INTEREST") || /interest earned|\bdividend/i.test(description)) return "Interest";
  if (/\bpeer payment|\bpayment app|\bperson to person/i.test(description)) return "Peer-to-peer";
  if (/\bfreelance|\bcontract payment/i.test(description)) return "Freelance";
  return "Other";
}

function nestedString(value: unknown, key: string): string {
  return value && typeof value === "object" ? String((value as Record<string, unknown>)[key] ?? "") : "";
}

export function classifyTransaction(transaction: TransactionLike, account: AccountLike = {}): Classification {
  const amount = Number(transaction.amount ?? 0);
  const description = normalizeDescription(transaction.merchant_name ?? transaction.original_description ?? transaction.name);
  const pfc = transaction.personal_finance_category;
  const primary = nestedString(pfc, "primary") || String(transaction.pfc_primary ?? "");
  const detailed = nestedString(pfc, "detailed") || String(transaction.pfc_detailed ?? "");
  const accountType = String(account.type ?? transaction.account_type ?? "").toLowerCase();

  if (detailed.toUpperCase() === "LOAN_PAYMENTS_CREDIT_CARD_PAYMENT" || cardPayment.test(description)) {
    return { kind: "card_payment", category: "Card payment", excludeReason: "Credit-card payoff; purchases are counted instead", needsReview: false };
  }
  if (investment.test(description)) {
    return { kind: amount >= 0 ? "expense" : "refund", category: "Savings/Investments", excludeReason: null, needsReview: false };
  }
  if (
    internalTransfer.test(description) ||
    (["TRANSFER_IN_ACCOUNT_TRANSFER", "TRANSFER_OUT_ACCOUNT_TRANSFER", "TRANSFER_OUT_SAVINGS"].includes(detailed.toUpperCase()) && /checking|savings|vault/i.test(description))
  ) {
    return { kind: "transfer", category: "Transfer", excludeReason: "Movement between your own accounts", needsReview: false };
  }
  if (amount < 0) {
    const income = accountType !== "credit" && (
      ["INCOME", "TRANSFER_IN"].includes(primary.toUpperCase()) ||
      /paycheck|salary|payroll|interest earned|mobile check deposit|peer payment|payment app|person to person/i.test(description)
    );
    if (income) {
      const category = incomeCategory(description, detailed);
      return { kind: "income", category, excludeReason: null, needsReview: category === "Other" };
    }
    const category = categoryFromDescription(description, primary, detailed);
    return { kind: "refund", category, excludeReason: null, needsReview: category === "Other" };
  }
  const category = categoryFromDescription(description, primary, detailed);
  return { kind: "expense", category, excludeReason: null, needsReview: category === "Other" || /^(payment app|peer payment|person to person)$/i.test(description) };
}

export function countedExpense(kind: string, amount: number, removed: boolean): number {
  if (removed) return 0;
  return kind === "expense" || kind === "refund" ? amount : 0;
}

export function countedIncome(kind: string, amount: number, pending: boolean, removed: boolean): number {
  return !pending && !removed && kind === "income" ? Math.abs(amount) : 0;
}
