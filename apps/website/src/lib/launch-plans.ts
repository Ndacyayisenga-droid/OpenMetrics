import type { Entitlement, Plan } from "@/lib/plans";

/** A plan sold once paid plans start, with its monthly price in euros, VAT excluded (ADR 022). */
export type LaunchPlan = Plan & { monthlyPriceEur: number };

const limit = (value: number | null): Entitlement => ({ included: true, limit: value });
const NOT_INCLUDED: Entitlement = { included: false, limit: null };

/**
 * The plans and prices of ADR 022, in the order the pricing page shows them. The allowances repeat
 * db/postgres/V53__create_launch_plans.sql (a test compares them); the prices are the ones the Stripe prices of
 * `OPENMETRICS_BILLING_PRICES` charge.
 */
export const LAUNCH_PLANS: readonly LaunchPlan[] = [
  {
    id: "free",
    name: "Free",
    monthlyPriceEur: 0,
    entitlements: {
      events: limit(10_000),
      non_production_events: limit(1_000),
      team_members: limit(2),
      api_keys: limit(2),
      shared_links: limit(1),
      require_mfa: NOT_INCLUDED,
    },
  },
  {
    id: "starter",
    name: "Starter",
    monthlyPriceEur: 12,
    entitlements: {
      events: limit(100_000),
      non_production_events: limit(10_000),
      team_members: limit(5),
      api_keys: limit(5),
      shared_links: limit(10),
      require_mfa: NOT_INCLUDED,
    },
  },
  {
    id: "team",
    name: "Team",
    monthlyPriceEur: 49,
    entitlements: {
      events: limit(1_000_000),
      non_production_events: limit(100_000),
      team_members: limit(20),
      api_keys: limit(20),
      shared_links: limit(50),
      require_mfa: limit(null),
    },
  },
  {
    id: "business",
    name: "Business",
    monthlyPriceEur: 149,
    entitlements: {
      events: limit(5_000_000),
      non_production_events: limit(500_000),
      team_members: limit(null),
      api_keys: limit(50),
      shared_links: limit(null),
      require_mfa: limit(null),
    },
  },
];

const EURO = new Intl.NumberFormat("en-IE", { style: "currency", currency: "EUR", maximumFractionDigits: 0 });

/** A monthly price in words: "Free" or "€12". */
export function formatPrice(monthlyPriceEur: number): string {
  return monthlyPriceEur === 0 ? "Free" : EURO.format(monthlyPriceEur);
}
