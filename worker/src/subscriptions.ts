import { normalizeDescription } from "./budgeting";

export type SubscriptionTransaction = {
  date: string;
  amount: number;
  description: string;
  merchantName?: string | null;
};

export type SubscriptionOverride = {
  subscription_key: string;
  display_name: string | null;
  cadence_days: number | null;
  next_renewal_date: string | null;
  hidden: number;
  confirmed: number;
};

export type DetectedSubscription = {
  key: string;
  name: string;
  amount: number;
  monthly_cost: number;
  cadence: "weekly" | "monthly" | "quarterly" | "yearly";
  cadence_days: number;
  next_renewal_date: string;
  last_charge_date: string;
  occurrence_count: number;
  confidence: "high" | "medium";
  confirmed: boolean;
};

// Deployments can add aliases for providers whose posted descriptions change over time.
const aliases: Array<[RegExp, string, string]> = [];

function identity(transaction: SubscriptionTransaction): { key: string; name: string } {
  const raw = normalizeDescription(transaction.merchantName || transaction.description);
  for (const [pattern, key, name] of aliases) {
    if (pattern.test(raw)) return { key, name };
  }
  const key = raw.replace(/\b(?:inc|llc|com|subscription|membership)\b/g, "").replace(/\s+/g, " ").trim();
  const name = String(transaction.merchantName || transaction.description).replace(/\s+/g, " ").trim();
  return { key: key || raw, name };
}

function daysBetween(left: string, right: string): number {
  return Math.round((Date.parse(right + "T00:00:00Z") - Date.parse(left + "T00:00:00Z")) / 86_400_000);
}

function addDays(value: string, days: number): string {
  const date = new Date(value + "T00:00:00Z");
  date.setUTCDate(date.getUTCDate() + days);
  return date.toISOString().slice(0, 10);
}

function median(values: number[]): number {
  const sorted = [...values].sort((a, b) => a - b);
  const middle = Math.floor(sorted.length / 2);
  return sorted.length % 2 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2;
}

function cadenceFor(intervals: number[]): { name: DetectedSubscription["cadence"]; days: number; matches: number } | null {
  const options: Array<{ name: DetectedSubscription["cadence"]; min: number; max: number; fallback: number }> = [
    { name: "weekly", min: 5, max: 9, fallback: 7 },
    { name: "monthly", min: 20, max: 40, fallback: 30 },
    { name: "quarterly", min: 75, max: 105, fallback: 91 },
    { name: "yearly", min: 330, max: 400, fallback: 365 },
  ];
  const ranked = options
    .map((option) => {
      const matching = intervals.filter((value) => value >= option.min && value <= option.max);
      return { name: option.name, days: matching.length ? Math.round(median(matching)) : option.fallback, matches: matching.length };
    })
    .sort((a, b) => b.matches - a.matches);
  return ranked[0]?.matches ? ranked[0] : null;
}

function stableAmountCluster(values: SubscriptionTransaction[]): SubscriptionTransaction[] {
  const candidates = values.map((seed) => values.filter((value) => Math.abs(value.amount - seed.amount) <= Math.max(1.05, seed.amount * 0.12)));
  return candidates.sort((a, b) => b.length - a.length || Date.parse(b[b.length - 1].date) - Date.parse(a[a.length - 1].date))[0] ?? [];
}

export function detectSubscriptions(
  transactions: SubscriptionTransaction[],
  overrides: SubscriptionOverride[],
  today: string,
): DetectedSubscription[] {
  const overrideMap = new Map(overrides.map((value) => [value.subscription_key, value]));
  const groups = new Map<string, { name: string; values: SubscriptionTransaction[] }>();
  for (const transaction of transactions) {
    if (!(transaction.amount > 0) || !/^\d{4}-\d{2}-\d{2}$/.test(transaction.date)) continue;
    const id = identity(transaction);
    const group = groups.get(id.key) ?? { name: id.name, values: [] };
    group.values.push(transaction);
    groups.set(id.key, group);
  }

  const detected: DetectedSubscription[] = [];
  for (const [key, group] of groups) {
    const override = overrideMap.get(key);
    if (override?.hidden) continue;

    const byDate = new Map<string, SubscriptionTransaction>();
    for (const value of group.values.sort((a, b) => a.date.localeCompare(b.date))) {
      const existing = byDate.get(value.date);
      if (!existing || value.amount > existing.amount) byDate.set(value.date, value);
    }
    const cluster = stableAmountCluster([...byDate.values()]).sort((a, b) => a.date.localeCompare(b.date));
    if (cluster.length < 2 && !override?.confirmed) continue;
    const intervals = cluster.slice(1).map((value, index) => daysBetween(cluster[index].date, value.date));
    const cadence = cadenceFor(intervals);
    const cadenceDays = override?.cadence_days || cadence?.days;
    if (!cadenceDays || (!cadence && !override?.confirmed)) continue;
    if (!override?.confirmed && cadence!.matches < 1) continue;

    const cadenceName: DetectedSubscription["cadence"] = cadence?.name ?? (
      cadenceDays <= 9 ? "weekly" : cadenceDays <= 45 ? "monthly" : cadenceDays <= 120 ? "quarterly" : "yearly"
    );
    const last = cluster[cluster.length - 1];
    let next = override?.next_renewal_date || addDays(last.date, cadenceDays);
    while (next < today) next = addDays(next, cadenceDays);
    const typicalAmount = Number(median(cluster.map((value) => value.amount)).toFixed(2));
    const monthlyCost = cadenceName === "weekly"
      ? typicalAmount * 52 / 12
      : cadenceName === "quarterly"
        ? typicalAmount / 3
        : cadenceName === "yearly"
          ? typicalAmount / 12
          : typicalAmount;
    const matchCount = cadence?.matches ?? 0;
    detected.push({
      key,
      name: override?.display_name || group.name,
      amount: typicalAmount,
      monthly_cost: Number(monthlyCost.toFixed(2)),
      cadence: cadenceName,
      cadence_days: cadenceDays,
      next_renewal_date: next,
      last_charge_date: last.date,
      occurrence_count: cluster.length,
      confidence: override?.confirmed || matchCount >= 3 ? "high" : "medium",
      confirmed: Boolean(override?.confirmed),
    });
  }
  return detected.sort((a, b) => a.next_renewal_date.localeCompare(b.next_renewal_date));
}
