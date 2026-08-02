import { classifyTransaction, countedExpense, countedIncome } from "./budgeting";
import { ALLOWED_CATEGORIES, ALLOWED_KINDS, EXPENSE_CATEGORIES, INCOME_CATEGORIES } from "./constants";
import { constantTimeEqual, decryptToken, encryptToken, parseBearer } from "./crypto";
import { detectSubscriptions, type SubscriptionOverride, type SubscriptionTransaction } from "./subscriptions";

type BudgetSecrets = {
  APP_API_TOKEN: string;
  MIGRATION_TOKEN?: string;
  PLAID_CLIENT_ID: string;
  PLAID_SECRET: string;
  PLAID_WEBHOOK_SECRET: string;
  TOKEN_ENCRYPTION_KEY: string;
};

type Env = CloudflareBindings & BudgetSecrets;

type ConnectionRow = {
  item_id: string;
  environment: string;
  institution_id: string;
  institution_name: string;
  encrypted_access_token: string;
  accounts_json: string;
  cursor: string;
  last_synced_at: string | null;
  last_error: string | null;
  created_at: string;
};

type AccountRow = Record<string, unknown> & {
  account_id: string;
  name: string;
  type: string | null;
};

type TransactionRow = Record<string, unknown> & {
  transaction_id: string;
  source: string;
  institution_name: string;
  posted_date: string;
  amount: number;
  description: string;
  merchant_name: string | null;
  automatic_kind: string;
  automatic_category: string;
  automatic_exclude_reason: string | null;
  automatic_needs_review: number;
  user_kind: string | null;
  user_category: string | null;
  pending: number;
  removed: number;
};

type PlaidObject = Record<string, unknown>;

class HttpError extends Error {
  constructor(public status: number, public code: string, message: string) {
    super(message);
  }
}

class PlaidError extends Error {
  constructor(public status: number, public payload: PlaidObject) {
    super(String(payload.error_message ?? payload.display_message ?? payload.error_code ?? "Plaid request failed"));
  }
}

const jsonHeaders = { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" };

function json(value: unknown, status = 200): Response {
  return new Response(JSON.stringify(value), { status, headers: jsonHeaders });
}

function round(value: number): number {
  return Number(value.toFixed(2));
}

function asString(value: unknown): string {
  return value == null ? "" : String(value);
}

function nullable(value: unknown): string | number | null {
  return value === undefined || value === null || value === "" ? null : value as string | number;
}

function nowIso(): string {
  return new Date().toISOString();
}

function localDate(timeZone: string): string {
  return new Intl.DateTimeFormat("en-CA", {
    timeZone,
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).format(new Date());
}

function daysInMonth(year: number, month: number): number {
  return new Date(Date.UTC(year, month, 0)).getUTCDate();
}

function addDays(value: string, amount: number): string {
  const date = new Date(value + "T00:00:00Z");
  date.setUTCDate(date.getUTCDate() + amount);
  return date.toISOString().slice(0, 10);
}

function publicBaseUrl(env: Env): string {
  const url = new URL(env.PUBLIC_BASE_URL);
  if (url.protocol !== "https:") throw new Error("PUBLIC_BASE_URL must use HTTPS");
  return url.origin;
}

async function bodyJson(request: Request): Promise<Record<string, unknown>> {
  const length = Number(request.headers.get("Content-Length") ?? 0);
  if (length > 1_500_000) throw new HttpError(413, "PAYLOAD_TOO_LARGE", "Request body is too large");
  try {
    const body = await request.json();
    if (!body || typeof body !== "object" || Array.isArray(body)) throw new Error("object required");
    return body as Record<string, unknown>;
  } catch {
    throw new HttpError(400, "INVALID_JSON", "A JSON object is required");
  }
}

async function requireAppAuth(request: Request, env: Env): Promise<void> {
  if (!(await constantTimeEqual(parseBearer(request), env.APP_API_TOKEN))) {
    throw new HttpError(401, "UNAUTHORIZED", "Authentication required");
  }
}

async function requireMigrationAuth(request: Request, env: Env): Promise<void> {
  const supplied = request.headers.get("X-Migration-Token") ?? "";
  if (!env.MIGRATION_TOKEN || !(await constantTimeEqual(supplied, env.MIGRATION_TOKEN))) {
    throw new HttpError(404, "NOT_FOUND", "Not found");
  }
}

async function plaidFetch(env: Env, path: string, body: PlaidObject): Promise<PlaidObject> {
  const plaidEnvironment = String(env.PLAID_ENV);
  const hostname = plaidEnvironment === "production" ? "production.plaid.com" : `${plaidEnvironment}.plaid.com`;
  const response = await fetch(`https://${hostname}${path}`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "Accept": "application/json",
      "PLAID-CLIENT-ID": env.PLAID_CLIENT_ID,
      "PLAID-SECRET": env.PLAID_SECRET,
      "Plaid-Version": "2020-09-14",
    },
    body: JSON.stringify(body),
  });
  const payload = await response.json() as PlaidObject;
  if (!response.ok) throw new PlaidError(response.status, payload);
  return payload;
}

function arrayObjects(value: unknown): PlaidObject[] {
  return Array.isArray(value) ? value.filter((item): item is PlaidObject => Boolean(item) && typeof item === "object" && !Array.isArray(item)) : [];
}

async function listConnections(env: Env): Promise<ConnectionRow[]> {
  const result = await env.DB.prepare(
    "SELECT * FROM plaid_connections WHERE environment = ? ORDER BY created_at ASC",
  ).bind(env.PLAID_ENV).all<ConnectionRow>();
  return result.results;
}

async function upsertAccounts(env: Env, itemId: string, institutionName: string, accounts: PlaidObject[]): Promise<void> {
  const timestamp = nowIso();
  const statements = accounts.flatMap((account) => {
    const accountId = asString(account.account_id || account.id).trim();
    if (!accountId) return [];
    const balances = account.balances && typeof account.balances === "object" ? account.balances as PlaidObject : {};
    return [env.DB.prepare(`
      INSERT INTO budget_accounts (
        account_id, item_id, environment, institution_name, name, official_name, mask,
        type, subtype, current_balance, available_balance, iso_currency_code, updated_at
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
      ON CONFLICT(account_id) DO UPDATE SET
        item_id=excluded.item_id, environment=excluded.environment,
        institution_name=excluded.institution_name, name=excluded.name,
        official_name=excluded.official_name, mask=excluded.mask, type=excluded.type,
        subtype=excluded.subtype,
        current_balance=COALESCE(excluded.current_balance, budget_accounts.current_balance),
        available_balance=COALESCE(excluded.available_balance, budget_accounts.available_balance),
        iso_currency_code=COALESCE(excluded.iso_currency_code, budget_accounts.iso_currency_code),
        updated_at=excluded.updated_at
    `).bind(
      accountId, itemId, env.PLAID_ENV, institutionName, asString(account.name || "Account"),
      nullable(account.official_name), nullable(account.mask), asString(account.type), asString(account.subtype),
      nullable(balances.current), nullable(balances.available), nullable(balances.iso_currency_code), timestamp,
    )];
  });
  if (statements.length) await env.DB.batch(statements);
}

async function accountMap(env: Env): Promise<Map<string, AccountRow>> {
  const result = await env.DB.prepare("SELECT * FROM budget_accounts").all<AccountRow>();
  return new Map(result.results.map((account) => [account.account_id, account]));
}

async function upsertTransactions(
  env: Env,
  connection: ConnectionRow,
  transactions: PlaidObject[],
  accounts: Map<string, AccountRow>,
): Promise<number> {
  const timestamp = nowIso();
  const statements: D1PreparedStatement[] = [];
  for (const transaction of transactions) {
    const transactionId = asString(transaction.transaction_id).trim();
    const accountId = asString(transaction.account_id).trim();
    const postedDate = asString(transaction.authorized_date || transaction.date).trim();
    if (!transactionId || !postedDate) continue;
    const account = accounts.get(accountId);
    const classification = classifyTransaction(transaction, account ?? {});
    const pfc = transaction.personal_finance_category && typeof transaction.personal_finance_category === "object"
      ? transaction.personal_finance_category as PlaidObject
      : {};
    statements.push(env.DB.prepare(`
      INSERT INTO budget_transactions (
        transaction_id, source, item_id, account_id, institution_name, account_name,
        posted_date, authorized_date, amount, description, merchant_name,
        original_description, pfc_primary, pfc_detailed, confidence, pending,
        pending_transaction_id, removed, automatic_kind, automatic_category,
        automatic_exclude_reason, automatic_needs_review, created_at, updated_at
      ) VALUES (?, 'plaid', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?, ?, ?, ?)
      ON CONFLICT(transaction_id) DO UPDATE SET
        item_id=excluded.item_id, account_id=excluded.account_id,
        institution_name=excluded.institution_name, account_name=excluded.account_name,
        posted_date=excluded.posted_date, authorized_date=excluded.authorized_date,
        amount=excluded.amount, description=excluded.description,
        merchant_name=excluded.merchant_name, original_description=excluded.original_description,
        pfc_primary=excluded.pfc_primary, pfc_detailed=excluded.pfc_detailed,
        confidence=excluded.confidence, pending=excluded.pending,
        pending_transaction_id=excluded.pending_transaction_id, removed=0,
        automatic_kind=excluded.automatic_kind, automatic_category=excluded.automatic_category,
        automatic_exclude_reason=excluded.automatic_exclude_reason,
        automatic_needs_review=excluded.automatic_needs_review, updated_at=excluded.updated_at
    `).bind(
      transactionId, connection.item_id, nullable(accountId), connection.institution_name,
      nullable(account?.name), postedDate, nullable(transaction.authorized_date), Number(transaction.amount ?? 0),
      asString(transaction.name || transaction.merchant_name || "Transaction"), nullable(transaction.merchant_name),
      nullable(transaction.original_description), nullable(pfc.primary), nullable(pfc.detailed), nullable(pfc.confidence_level),
      transaction.pending ? 1 : 0, nullable(transaction.pending_transaction_id), classification.kind,
      classification.category, classification.excludeReason, classification.needsReview ? 1 : 0, timestamp, timestamp,
    ));
    if (transaction.pending_transaction_id) {
      statements.push(env.DB.prepare(
        "UPDATE budget_transactions SET removed=1, updated_at=? WHERE transaction_id=?",
      ).bind(timestamp, asString(transaction.pending_transaction_id)));
    }
  }
  if (statements.length) await env.DB.batch(statements);
  return transactions.length;
}

async function acquireSyncLock(env: Env): Promise<boolean> {
  const now = nowIso();
  const expires = new Date(Date.now() + 10 * 60_000).toISOString();
  const result = await env.DB.prepare(`
    INSERT INTO sync_locks (lock_name, expires_at) VALUES ('plaid', ?)
    ON CONFLICT(lock_name) DO UPDATE SET expires_at=excluded.expires_at
    WHERE sync_locks.expires_at < ?
  `).bind(expires, now).run();
  return (result.meta.changes ?? 0) > 0;
}

async function releaseSyncLock(env: Env): Promise<void> {
  await env.DB.prepare("DELETE FROM sync_locks WHERE lock_name='plaid'").run();
}

async function syncConnection(env: Env, connection: ConnectionRow): Promise<Record<string, unknown>> {
  const accessToken = await decryptToken(connection.encrypted_access_token, env.TOKEN_ENCRYPTION_KEY);
  const originalCursor = connection.cursor || "";
  for (let attempt = 0; attempt < 2; attempt += 1) {
    let cursor = originalCursor;
    let added = 0;
    let modified = 0;
    let removed = 0;
    try {
      while (true) {
        const response = await plaidFetch(env, "/transactions/sync", {
          access_token: accessToken,
          cursor,
          count: 500,
          options: {
            include_original_description: true,
            personal_finance_category_version: "v2",
          },
        });
        const plaidAccounts = arrayObjects(response.accounts);
        if (plaidAccounts.length) await upsertAccounts(env, connection.item_id, connection.institution_name, plaidAccounts);
        const accounts = await accountMap(env);
        const addedRows = arrayObjects(response.added);
        const modifiedRows = arrayObjects(response.modified);
        added += await upsertTransactions(env, connection, addedRows, accounts);
        modified += await upsertTransactions(env, connection, modifiedRows, accounts);
        const removedRows = arrayObjects(response.removed).map((value) => asString(value.transaction_id)).filter(Boolean);
        if (removedRows.length) {
          const timestamp = nowIso();
          const results = await env.DB.batch(removedRows.map((id) => env.DB.prepare(
            "UPDATE budget_transactions SET removed=1, updated_at=? WHERE transaction_id=?",
          ).bind(timestamp, id)));
          removed += results.reduce((sum, result) => sum + Number(result.meta.changes ?? 0), 0);
        }
        cursor = asString(response.next_cursor);
        if (!response.has_more) break;
      }
      await env.DB.prepare(`
        UPDATE plaid_connections SET cursor=?, last_synced_at=?, last_error=NULL, updated_at=? WHERE item_id=?
      `).bind(cursor, nowIso(), nowIso(), connection.item_id).run();
      return { institution_name: connection.institution_name, added, modified, removed };
    } catch (error) {
      if (error instanceof PlaidError && error.payload.error_code === "TRANSACTIONS_SYNC_MUTATION_DURING_PAGINATION" && attempt === 0) continue;
      const message = error instanceof Error ? error.message : "Unknown sync failure";
      await env.DB.prepare(`
        UPDATE plaid_connections SET last_synced_at=?, last_error=?, updated_at=? WHERE item_id=?
      `).bind(nowIso(), message.slice(0, 500), nowIso(), connection.item_id).run();
      throw error;
    }
  }
  throw new Error("Transaction sync could not complete");
}

async function syncAll(env: Env): Promise<Record<string, unknown>> {
  if (!(await acquireSyncLock(env))) return { ok: true, already_running: true, results: [], errors: [] };
  try {
    const results: Record<string, unknown>[] = [];
    const errors: Record<string, unknown>[] = [];
    for (const connection of await listConnections(env)) {
      try {
        results.push(await syncConnection(env, connection));
      } catch (error) {
        console.error(JSON.stringify({ event: "plaid_sync_error", institution: connection.institution_name, message: error instanceof Error ? error.message : "unknown" }));
        errors.push({ institution_name: connection.institution_name, error: error instanceof PlaidError ? error.payload.error_code : "SYNC_ERROR", message: error instanceof Error ? error.message : "Unknown sync failure" });
      }
    }
    return { ok: errors.length === 0, results, errors };
  } finally {
    await releaseSyncLock(env);
  }
}

function transactionPayload(row: TransactionRow): Record<string, unknown> {
  const kind = row.user_kind || row.automatic_kind;
  const category = row.user_category || row.automatic_category;
  const pending = Boolean(row.pending);
  const removed = Boolean(row.removed);
  const amount = Number(row.amount);
  return {
    transaction_id: row.transaction_id,
    source: row.source,
    institution_name: row.institution_name,
    account_name: row.account_name,
    date: row.posted_date,
    amount,
    description: row.merchant_name || row.description,
    original_description: row.original_description,
    kind,
    category,
    pending,
    removed,
    needs_review: Boolean(row.automatic_needs_review) && !row.user_kind && !row.user_category,
    exclude_reason: row.automatic_exclude_reason,
    counted_expense: countedExpense(kind, amount, removed),
    counted_income: countedIncome(kind, amount, pending, removed),
    user_overridden: Boolean(row.user_kind || row.user_category),
  };
}

async function transactionsFor(env: Env, year: number, month: number | null, limit = 5000): Promise<Record<string, unknown>[]> {
  const prefix = month ? `${year.toString().padStart(4, "0")}-${month.toString().padStart(2, "0")}` : year.toString().padStart(4, "0");
  const result = await env.DB.prepare(`
    SELECT * FROM budget_transactions
    WHERE removed=0 AND substr(posted_date, 1, ?)=?
    ORDER BY posted_date DESC, created_at DESC LIMIT ?
  `).bind(prefix.length, prefix, Math.max(1, Math.min(limit, 5000))).all<TransactionRow>();
  return result.results.map(transactionPayload);
}

async function accountsPayload(env: Env): Promise<Record<string, unknown>[]> {
  const result = await env.DB.prepare(`
    SELECT account_id, institution_name, name, mask, type, subtype,
           current_balance, available_balance, iso_currency_code, updated_at
    FROM budget_accounts WHERE environment=? ORDER BY institution_name, name
  `).bind(env.PLAID_ENV).all();
  return result.results;
}

async function dashboard(env: Env, year: number, month: number): Promise<Record<string, unknown>> {
  const [monthTransactions, yearTransactions, budgetResult, accounts, syncRow] = await Promise.all([
    transactionsFor(env, year, month),
    transactionsFor(env, year, null),
    env.DB.prepare("SELECT category, planned_amount FROM monthly_budgets WHERE year=? AND month=?").bind(year, month).all<{ category: string; planned_amount: number }>(),
    accountsPayload(env),
    env.DB.prepare("SELECT MAX(last_synced_at) AS value FROM plaid_connections").first<{ value: string | null }>(),
  ]);
  const budgets = new Map(budgetResult.results.map((row) => [row.category, Number(row.planned_amount)]));
  const categorySpend = new Map<string, number>();
  for (const transaction of monthTransactions) {
    const amount = Number(transaction.counted_expense ?? 0);
    if (amount) categorySpend.set(asString(transaction.category), (categorySpend.get(asString(transaction.category)) ?? 0) + amount);
  }
  const categories = EXPENSE_CATEGORIES.map((category) => {
    const planned = budgets.get(category) ?? 0;
    const spent = round(categorySpend.get(category) ?? 0);
    return {
      category,
      planned: round(planned),
      spent,
      remaining: round(planned - spent),
      progress: planned > 0 ? Number((spent / planned).toFixed(4)) : spent > 0 ? 1 : 0,
    };
  });
  const spent = round(monthTransactions.reduce((sum, value) => sum + Number(value.counted_expense ?? 0), 0));
  const income = round(monthTransactions.reduce((sum, value) => sum + Number(value.counted_income ?? 0), 0));
  const planned = round([...budgets.values()].reduce((sum, value) => sum + value, 0));
  const remaining = round(planned - spent);
  const today = localDate(env.APP_TIME_ZONE);
  const [todayYear, todayMonth, todayDay] = today.split("-").map(Number);
  const daysRemaining = year < todayYear || (year === todayYear && month < todayMonth)
    ? 0
    : year === todayYear && month === todayMonth
      ? daysInMonth(year, month) - todayDay + 1
      : daysInMonth(year, month);
  const monthly = Array.from({ length: 12 }, (_, index) => {
    const monthNumber = index + 1;
    const values = yearTransactions.filter((transaction) => Number(asString(transaction.date).slice(5, 7)) === monthNumber);
    return {
      month: monthNumber,
      spent: round(values.reduce((sum, value) => sum + Number(value.counted_expense ?? 0), 0)),
      income: round(values.reduce((sum, value) => sum + Number(value.counted_income ?? 0), 0)),
    };
  });
  return {
    year,
    month,
    planned,
    spent,
    remaining,
    income,
    net: round(income - spent),
    safe_to_spend_today: daysRemaining ? round(Math.max(remaining, 0) / daysRemaining) : 0,
    days_remaining: daysRemaining,
    year_spent: round(yearTransactions.reduce((sum, value) => sum + Number(value.counted_expense ?? 0), 0)),
    year_income: round(yearTransactions.reduce((sum, value) => sum + Number(value.counted_income ?? 0), 0)),
    review_count: monthTransactions.filter((value) => value.needs_review && !value.pending).length,
    pending_count: monthTransactions.filter((value) => value.pending).length,
    transfer_count: monthTransactions.filter((value) => value.kind === "transfer").length,
    categories,
    monthly,
    recent_transactions: monthTransactions.slice(0, 12),
    card_payments: monthTransactions.filter((value) => value.kind === "card_payment").slice(0, 5),
    accounts,
    last_synced_at: syncRow?.value ?? null,
    expense_categories: EXPENSE_CATEGORIES,
    income_categories: INCOME_CATEGORIES,
  };
}

async function subscriptionsPayload(env: Env): Promise<Record<string, unknown>> {
  const [transactions, overrides] = await Promise.all([
    env.DB.prepare(`
      SELECT posted_date AS date, amount, description, merchant_name
      FROM budget_transactions
      WHERE removed=0 AND pending=0
        AND COALESCE(user_kind, automatic_kind)='expense'
        AND COALESCE(user_category, automatic_category)='Subscriptions'
      ORDER BY posted_date ASC
    `).all<{ date: string; amount: number; description: string; merchant_name: string | null }>(),
    env.DB.prepare("SELECT * FROM subscription_overrides").all<SubscriptionOverride>(),
  ]);
  const detected = detectSubscriptions(
    transactions.results.map((row): SubscriptionTransaction => ({
      date: row.date,
      amount: Number(row.amount),
      description: row.description,
      merchantName: row.merchant_name,
    })),
    overrides.results,
    localDate(env.APP_TIME_ZONE),
  );
  return {
    subscriptions: detected,
    monthly_total: round(detected.reduce((sum, value) => sum + value.monthly_cost, 0)),
    detected_count: detected.length,
    generated_at: nowIso(),
  };
}

async function weeklySummary(env: Env): Promise<Record<string, unknown>> {
  const today = localDate(env.APP_TIME_ZONE);
  const start = addDays(today, -6);
  const [year, month] = today.split("-").map(Number);
  const [data, rows, subscriptionData] = await Promise.all([
    dashboard(env, year, month),
    env.DB.prepare("SELECT * FROM budget_transactions WHERE removed=0 AND posted_date BETWEEN ? AND ?").bind(start, today).all<TransactionRow>(),
    subscriptionsPayload(env),
  ]);
  const transactions = rows.results.map(transactionPayload);
  const weeklySpent = round(transactions.reduce((sum, value) => sum + Number(value.counted_expense ?? 0), 0));
  const categoryTotals = new Map<string, number>();
  for (const transaction of transactions) {
    const value = Number(transaction.counted_expense ?? 0);
    if (value) categoryTotals.set(asString(transaction.category), (categoryTotals.get(asString(transaction.category)) ?? 0) + value);
  }
  const top = [...categoryTotals.entries()].sort((a, b) => b[1] - a[1])[0] ?? null;
  const nextWeek = addDays(today, 7);
  const renewing = (subscriptionData.subscriptions as Array<Record<string, unknown>>).filter((item) => {
    const date = asString(item.next_renewal_date);
    return date >= today && date <= nextWeek;
  });
  return {
    period_start: start,
    period_end: today,
    spent: weeklySpent,
    monthly_spent: data.spent,
    monthly_planned: data.planned,
    monthly_remaining: data.remaining,
    top_category: top ? { category: top[0], spent: round(top[1]) } : null,
    renewing_subscriptions: renewing,
  };
}

async function importRows(request: Request, env: Env): Promise<Response> {
  await requireMigrationAuth(request, env);
  const body = await bodyJson(request);
  const kind = asString(body.kind);
  const rows = Array.isArray(body.rows) ? body.rows.filter((row): row is Record<string, unknown> => Boolean(row) && typeof row === "object" && !Array.isArray(row)) : [];
  if (!rows.length || rows.length > 100) throw new HttpError(400, "INVALID_REQUEST", "rows must contain 1-100 records");
  const timestamp = nowIso();
  const statements: D1PreparedStatement[] = [];
  if (kind === "connections") {
    for (const row of rows) {
      const encrypted = await encryptToken(asString(row.access_token), env.TOKEN_ENCRYPTION_KEY);
      statements.push(env.DB.prepare(`
        INSERT INTO plaid_connections (
          item_id, environment, institution_id, institution_name, encrypted_access_token,
          accounts_json, cursor, last_synced_at, last_error, created_at, updated_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        ON CONFLICT(item_id) DO UPDATE SET
          environment=excluded.environment, institution_id=excluded.institution_id,
          institution_name=excluded.institution_name, encrypted_access_token=excluded.encrypted_access_token,
          accounts_json=excluded.accounts_json, cursor=excluded.cursor,
          last_synced_at=excluded.last_synced_at, last_error=excluded.last_error,
          updated_at=excluded.updated_at
      `).bind(
        asString(row.item_id), asString(row.environment || env.PLAID_ENV), asString(row.institution_id),
        asString(row.institution_name), encrypted, JSON.stringify(row.accounts ?? []), asString(row.cursor),
        nullable(row.last_synced_at), nullable(row.last_error), asString(row.created_at || timestamp), timestamp,
      ));
    }
  } else if (kind === "accounts") {
    for (const row of rows) statements.push(env.DB.prepare(`
      INSERT INTO budget_accounts (
        account_id,item_id,environment,institution_name,name,official_name,mask,type,subtype,
        current_balance,available_balance,iso_currency_code,updated_at
      ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)
      ON CONFLICT(account_id) DO UPDATE SET
        item_id=excluded.item_id,environment=excluded.environment,institution_name=excluded.institution_name,
        name=excluded.name,official_name=excluded.official_name,mask=excluded.mask,type=excluded.type,
        subtype=excluded.subtype,current_balance=excluded.current_balance,
        available_balance=excluded.available_balance,iso_currency_code=excluded.iso_currency_code,updated_at=excluded.updated_at
    `).bind(
      asString(row.account_id), nullable(row.item_id), asString(row.environment), asString(row.institution_name),
      asString(row.name), nullable(row.official_name), nullable(row.mask), nullable(row.type), nullable(row.subtype),
      nullable(row.current_balance), nullable(row.available_balance), nullable(row.iso_currency_code), asString(row.updated_at || timestamp),
    ));
  } else if (kind === "transactions") {
    for (const row of rows) statements.push(env.DB.prepare(`
      INSERT INTO budget_transactions (
        transaction_id,source,item_id,account_id,institution_name,account_name,posted_date,authorized_date,
        amount,description,merchant_name,original_description,pfc_primary,pfc_detailed,confidence,pending,
        pending_transaction_id,removed,automatic_kind,automatic_category,automatic_exclude_reason,
        automatic_needs_review,user_kind,user_category,user_note,created_at,updated_at
      ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
      ON CONFLICT(transaction_id) DO UPDATE SET
        source=excluded.source,item_id=excluded.item_id,account_id=excluded.account_id,
        institution_name=excluded.institution_name,account_name=excluded.account_name,
        posted_date=excluded.posted_date,authorized_date=excluded.authorized_date,amount=excluded.amount,
        description=excluded.description,merchant_name=excluded.merchant_name,
        original_description=excluded.original_description,pfc_primary=excluded.pfc_primary,
        pfc_detailed=excluded.pfc_detailed,confidence=excluded.confidence,pending=excluded.pending,
        pending_transaction_id=excluded.pending_transaction_id,removed=excluded.removed,
        automatic_kind=excluded.automatic_kind,automatic_category=excluded.automatic_category,
        automatic_exclude_reason=excluded.automatic_exclude_reason,
        automatic_needs_review=excluded.automatic_needs_review,user_kind=excluded.user_kind,
        user_category=excluded.user_category,user_note=excluded.user_note,updated_at=excluded.updated_at
    `).bind(
      asString(row.transaction_id),asString(row.source),nullable(row.item_id),nullable(row.account_id),
      asString(row.institution_name),nullable(row.account_name),asString(row.posted_date),nullable(row.authorized_date),
      Number(row.amount ?? 0),asString(row.description),nullable(row.merchant_name),nullable(row.original_description),
      nullable(row.pfc_primary),nullable(row.pfc_detailed),nullable(row.confidence),Number(row.pending ?? 0),
      nullable(row.pending_transaction_id),Number(row.removed ?? 0),asString(row.automatic_kind),
      asString(row.automatic_category),nullable(row.automatic_exclude_reason),Number(row.automatic_needs_review ?? 0),
      nullable(row.user_kind),nullable(row.user_category),nullable(row.user_note),asString(row.created_at || timestamp),
      asString(row.updated_at || timestamp),
    ));
  } else if (kind === "budgets") {
    for (const row of rows) statements.push(env.DB.prepare(`
      INSERT INTO monthly_budgets (year,month,category,planned_amount,updated_at) VALUES (?,?,?,?,?)
      ON CONFLICT(year,month,category) DO UPDATE SET planned_amount=excluded.planned_amount,updated_at=excluded.updated_at
    `).bind(Number(row.year), Number(row.month), asString(row.category), Number(row.planned_amount ?? 0), asString(row.updated_at || timestamp)));
  } else {
    throw new HttpError(400, "INVALID_REQUEST", "Unknown import kind");
  }
  await env.DB.batch(statements);
  return json({ imported: statements.length, kind });
}

async function configureWebhooks(request: Request, env: Env): Promise<Response> {
  await requireMigrationAuth(request, env);
  const webhook = `${publicBaseUrl(env)}/api/webhooks/plaid?key=${encodeURIComponent(env.PLAID_WEBHOOK_SECRET)}`;
  const results: Record<string, unknown>[] = [];
  for (const connection of await listConnections(env)) {
    const accessToken = await decryptToken(connection.encrypted_access_token, env.TOKEN_ENCRYPTION_KEY);
    const result = await plaidFetch(env, "/item/webhook/update", { access_token: accessToken, webhook });
    results.push({ institution_name: connection.institution_name, item_id: result.item_id });
  }
  return json({ configured: results.length, results });
}

async function route(request: Request, env: Env, ctx: ExecutionContext): Promise<Response> {
  const url = new URL(request.url);
  const path = url.pathname.replace(/\/$/, "") || "/";

  if (path === "/health" && request.method === "GET") {
    const row = await env.DB.prepare("SELECT COUNT(*) AS count FROM plaid_connections").first<{ count: number }>();
    return json({ ok: true, service: "personal-budget", connected_count: Number(row?.count ?? 0) });
  }
  if (path === "/api/webhooks/plaid" && request.method === "POST") {
    if (!(await constantTimeEqual(url.searchParams.get("key") ?? "", env.PLAID_WEBHOOK_SECRET))) throw new HttpError(404, "NOT_FOUND", "Not found");
    ctx.waitUntil(syncAll(env).then((result) => console.log(JSON.stringify({ event: "plaid_webhook_sync", ...result }))));
    return json({ received: true }, 202);
  }
  if (path === "/api/admin/import" && request.method === "POST") return importRows(request, env);
  if (path === "/api/admin/configure-webhooks" && request.method === "POST") return configureWebhooks(request, env);

  if (!path.startsWith("/api/")) return json({ error: "NOT_FOUND", message: "Not found" }, 404);
  await requireAppAuth(request, env);

  if (path === "/api/connections" && request.method === "GET") {
    const connections = (await listConnections(env)).map((connection) => ({
      item_id: connection.item_id,
      environment: connection.environment,
      institution_id: connection.institution_id,
      institution_name: connection.institution_name,
      accounts: JSON.parse(connection.accounts_json || "[]"),
      created_at: connection.created_at,
      last_synced_at: connection.last_synced_at,
      last_error: connection.last_error,
    }));
    return json({ environment: env.PLAID_ENV, connections });
  }
  if (path === "/api/accounts" && request.method === "GET") return json({ accounts: await accountsPayload(env) });
  if (path === "/api/link-token" && request.method === "POST") {
    const response = await plaidFetch(env, "/link/token/create", {
      products: ["transactions"],
      client_name: env.PLAID_CLIENT_NAME,
      country_codes: ["US"],
      language: "en",
      user: { client_user_id: env.PLAID_CLIENT_USER_ID },
      android_package_name: env.ANDROID_PACKAGE_NAME,
      transactions: { days_requested: 730 },
      webhook: `${publicBaseUrl(env)}/api/webhooks/plaid?key=${encodeURIComponent(env.PLAID_WEBHOOK_SECRET)}`,
    });
    return json({ link_token: response.link_token });
  }
  if (path === "/api/exchange-public-token" && request.method === "POST") {
    const body = await bodyJson(request);
    const publicToken = asString(body.public_token).trim();
    const institutionId = asString(body.institution_id).trim();
    const institutionName = asString(body.institution_name).trim();
    const accounts = arrayObjects(body.accounts);
    if (!publicToken || !institutionId || !institutionName) throw new HttpError(400, "INVALID_REQUEST", "public_token, institution_id, and institution_name are required");
    const duplicate = await env.DB.prepare("SELECT item_id FROM plaid_connections WHERE environment=? AND institution_id=?").bind(env.PLAID_ENV, institutionId).first();
    if (duplicate) throw new HttpError(409, "DUPLICATE_INSTITUTION", `${institutionName} is already connected. Use update mode instead.`);
    const exchanged = await plaidFetch(env, "/item/public_token/exchange", { public_token: publicToken });
    const timestamp = nowIso();
    const encrypted = await encryptToken(asString(exchanged.access_token), env.TOKEN_ENCRYPTION_KEY);
    await env.DB.prepare(`
      INSERT INTO plaid_connections (
        item_id,environment,institution_id,institution_name,encrypted_access_token,
        accounts_json,cursor,created_at,updated_at
      ) VALUES (?,?,?,?,?,?,'',?,?)
    `).bind(asString(exchanged.item_id), env.PLAID_ENV, institutionId, institutionName, encrypted, JSON.stringify(accounts), timestamp, timestamp).run();
    await upsertAccounts(env, asString(exchanged.item_id), institutionName, accounts);
    return json({ connection: { item_id: exchanged.item_id, institution_id: institutionId, institution_name: institutionName, accounts, created_at: timestamp } }, 201);
  }
  if (path === "/api/sync" && request.method === "POST") return json(await syncAll(env));
  if (path === "/api/dashboard" && request.method === "GET") {
    const today = localDate(env.APP_TIME_ZONE).split("-").map(Number);
    const year = Number(url.searchParams.get("year") || today[0]);
    const month = Number(url.searchParams.get("month") || today[1]);
    if (!Number.isInteger(year) || !Number.isInteger(month) || month < 1 || month > 12) throw new HttpError(400, "INVALID_REQUEST", "A valid year and month are required");
    return json(await dashboard(env, year, month));
  }
  if (path === "/api/transactions" && request.method === "GET") {
    const today = localDate(env.APP_TIME_ZONE).split("-").map(Number);
    const year = Number(url.searchParams.get("year") || today[0]);
    const month = Number(url.searchParams.get("month") || today[1]);
    const filter = url.searchParams.get("filter") || "all";
    let transactions = await transactionsFor(env, year, month, Number(url.searchParams.get("limit") || 300));
    if (filter === "review") transactions = transactions.filter((value) => value.needs_review && !value.pending);
    if (filter === "spending") transactions = transactions.filter((value) => value.kind === "expense" || value.kind === "refund");
    if (filter === "income") transactions = transactions.filter((value) => value.kind === "income");
    if (filter === "excluded" || filter === "transfers") transactions = transactions.filter((value) => ["transfer", "card_payment", "ignored"].includes(asString(value.kind)));
    return json({ transactions });
  }
  const transactionMatch = path.match(/^\/api\/transactions\/(.+)$/);
  if (transactionMatch && request.method === "PATCH") {
    const body = await bodyJson(request);
    const category = body.category == null ? null : asString(body.category);
    const kind = body.kind == null ? null : asString(body.kind);
    if (category && !ALLOWED_CATEGORIES.has(category)) throw new HttpError(400, "INVALID_REQUEST", "Unknown category");
    if (kind && !ALLOWED_KINDS.has(kind)) throw new HttpError(400, "INVALID_REQUEST", "Unsupported transaction kind");
    const result = await env.DB.prepare(`
      UPDATE budget_transactions SET
        user_category=COALESCE(?,user_category),user_kind=COALESCE(?,user_kind),
        user_note=COALESCE(?,user_note),updated_at=? WHERE transaction_id=?
    `).bind(category, kind, nullable(body.note), nowIso(), decodeURIComponent(transactionMatch[1])).run();
    if (!(result.meta.changes ?? 0)) throw new HttpError(404, "NOT_FOUND", "Transaction not found");
    return json({ ok: true });
  }
  if (path === "/api/budgets" && request.method === "PUT") {
    const body = await bodyJson(request);
    const year = Number(body.year);
    const month = Number(body.month);
    const category = asString(body.category);
    const planned = Number(body.planned_amount);
    if (!EXPENSE_CATEGORIES.includes(category as typeof EXPENSE_CATEGORIES[number]) || !Number.isInteger(year) || month < 1 || month > 12 || planned < 0) {
      throw new HttpError(400, "INVALID_REQUEST", "Invalid budget category, month, or amount");
    }
    await env.DB.prepare(`
      INSERT INTO monthly_budgets (year,month,category,planned_amount,updated_at) VALUES (?,?,?,?,?)
      ON CONFLICT(year,month,category) DO UPDATE SET planned_amount=excluded.planned_amount,updated_at=excluded.updated_at
    `).bind(year, month, category, planned, nowIso()).run();
    return json({ ok: true });
  }
  if (path === "/api/subscriptions" && request.method === "GET") return json(await subscriptionsPayload(env));
  const subscriptionMatch = path.match(/^\/api\/subscriptions\/(.+)$/);
  if (subscriptionMatch && request.method === "PATCH") {
    const body = await bodyJson(request);
    const key = decodeURIComponent(subscriptionMatch[1]);
    const existing = await env.DB.prepare(
      "SELECT hidden,confirmed FROM subscription_overrides WHERE subscription_key = ?",
    ).bind(key).first<{ hidden: number; confirmed: number }>();
    await env.DB.prepare(`
      INSERT INTO subscription_overrides (
        subscription_key,display_name,cadence_days,next_renewal_date,hidden,confirmed,updated_at
      ) VALUES (?,?,?,?,?,?,?)
      ON CONFLICT(subscription_key) DO UPDATE SET
        display_name=COALESCE(excluded.display_name,subscription_overrides.display_name),
        cadence_days=COALESCE(excluded.cadence_days,subscription_overrides.cadence_days),
        next_renewal_date=COALESCE(excluded.next_renewal_date,subscription_overrides.next_renewal_date),
        hidden=COALESCE(excluded.hidden,subscription_overrides.hidden),
        confirmed=COALESCE(excluded.confirmed,subscription_overrides.confirmed),updated_at=excluded.updated_at
    `).bind(
      key, nullable(body.display_name), nullable(body.cadence_days), nullable(body.next_renewal_date),
      body.hidden == null ? existing?.hidden ?? 0 : body.hidden ? 1 : 0,
      body.confirmed == null ? existing?.confirmed ?? 0 : body.confirmed ? 1 : 0,
      nowIso(),
    ).run();
    return json({ ok: true });
  }
  if (path === "/api/weekly-summary" && request.method === "GET") return json(await weeklySummary(env));
  throw new HttpError(404, "NOT_FOUND", "Not found");
}

export default {
  async fetch(request: Request, env: Env, ctx: ExecutionContext): Promise<Response> {
    try {
      return await route(request, env, ctx);
    } catch (error) {
      if (error instanceof HttpError) return json({ error: error.code, message: error.message }, error.status);
      if (error instanceof PlaidError) {
        const code = asString(error.payload.error_code || "PLAID_ERROR");
        return json({ error: code, message: error.message }, error.status >= 400 && error.status < 500 ? error.status : 502);
      }
      console.error(JSON.stringify({ event: "request_error", message: error instanceof Error ? error.message : "unknown" }));
      return json({ error: "SERVER_ERROR", message: "The budget service hit an unexpected error" }, 500);
    }
  },

  async scheduled(event: ScheduledController, env: Env, ctx: ExecutionContext): Promise<void> {
    ctx.waitUntil(syncAll(env).then((result) => console.log(JSON.stringify({ event: "scheduled_sync", cron: event.cron, ...result }))));
  },
} satisfies ExportedHandler<Env>;
