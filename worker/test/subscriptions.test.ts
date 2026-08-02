import { describe, expect, it } from "vitest";
import { detectSubscriptions } from "../src/subscriptions";

describe("subscription detection", () => {
  it("detects a stable monthly pattern", () => {
    const detected = detectSubscriptions([
      { date: "2026-05-15", amount: 9.99, description: "STREAMING SERVICE", merchantName: "Streaming Service" },
      { date: "2026-06-15", amount: 9.99, description: "STREAMING SERVICE", merchantName: "Streaming Service" },
      { date: "2026-07-15", amount: 9.99, description: "STREAMING SERVICE", merchantName: "Streaming Service" },
    ], [], "2026-08-01");
    expect(detected).toHaveLength(1);
    expect(detected[0]).toMatchObject({ key: "streaming service", cadence: "monthly", next_renewal_date: "2026-08-15" });
  });

  it("collapses same-day duplicates", () => {
    const detected = detectSubscriptions([
      { date: "2026-02-18", amount: 14, description: "DESIGN TOOL", merchantName: "Design Tool" },
      { date: "2026-02-18", amount: 14, description: "DESIGN TOOL", merchantName: "Design Tool" },
    ], [], "2026-08-01");
    expect(detected).toEqual([]);
  });

  it("does not call a one-off charge recurring", () => {
    expect(detectSubscriptions([
      { date: "2026-02-13", amount: 10.46, description: "ONE TIME SERVICE", merchantName: "One Time Service" },
    ], [], "2026-08-01")).toEqual([]);
  });
});
