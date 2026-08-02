import { describe, expect, it } from "vitest";
import { classifyTransaction } from "../src/budgeting";

describe("budget classification", () => {
  it("excludes credit-card payoffs", () => {
    expect(classifyTransaction({ name: "CREDIT CARD AUTOPAY PAYMENT", amount: 1200 }, { type: "depository" }).kind).toBe("card_payment");
  });

  it("excludes movement between checking and savings", () => {
    expect(classifyTransaction({ name: "FROM SAVINGS", amount: -1000 }, { type: "depository" }).kind).toBe("transfer");
  });

  it("uses Plaid detail for vehicle payments and insurance", () => {
    expect(classifyTransaction({ name: "AUTO LOAN", amount: 525, personal_finance_category: { detailed: "LOAN_PAYMENTS_CAR_PAYMENT" } }, { type: "depository" }).category).toBe("Transportation");
    expect(classifyTransaction({ name: "CAR INSURANCE", amount: 150, personal_finance_category: { detailed: "GENERAL_SERVICES_INSURANCE" } }, { type: "depository" }).category).toBe("Transportation");
  });
});
