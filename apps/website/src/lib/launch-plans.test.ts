import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { formatPrice, LAUNCH_PLANS } from "./launch-plans";

/** The entitlements V53 inserts: plan → feature → quantity (null for no limit). */
function migrationEntitlements(): Map<string, Map<string, number | null>> {
  // Tests run in apps/website.
  const sql = readFileSync(resolve("..", "..", "db", "postgres", "V53__create_launch_plans.sql"), "utf8");
  const plans = new Map<string, Map<string, number | null>>();
  for (const [, plan, feature, quantity] of sql.matchAll(/\('([a-z_]+)', '([a-z_]+)', (NULL|\d+)\)/g)) {
    const features = plans.get(plan) ?? new Map<string, number | null>();
    features.set(feature, quantity === "NULL" ? null : Number(quantity));
    plans.set(plan, features);
  }
  return plans;
}

describe("LAUNCH_PLANS", () => {
  it("lists the same plans and allowances as the database migration", () => {
    const migration = migrationEntitlements();
    expect(LAUNCH_PLANS.map((plan) => plan.id)).toEqual([...migration.keys()]);
    for (const plan of LAUNCH_PLANS) {
      const included = Object.entries(plan.entitlements)
        .filter(([, entitlement]) => entitlement.included)
        .map(([feature, entitlement]): [string, number | null] => [feature, entitlement.limit]);
      expect(new Map(included), plan.id).toEqual(migration.get(plan.id));
    }
  });

  it("gets more expensive as the allowances grow", () => {
    const prices = LAUNCH_PLANS.map((plan) => plan.monthlyPriceEur);
    expect(prices).toEqual([...prices].sort((a, b) => a - b));
    expect(prices[0]).toBe(0);
  });
});

describe("formatPrice", () => {
  it("writes a price in euros, or Free", () => {
    expect(formatPrice(0)).toBe("Free");
    expect(formatPrice(49)).toBe("€49");
  });
});
