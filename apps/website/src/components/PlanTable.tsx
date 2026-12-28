import type { Entitlement, Plan } from "@/lib/plans";

const ROWS: ReadonlyArray<{ feature: keyof Plan["entitlements"]; label: string; unit?: string }> = [
  { feature: "events", label: "Events per month" },
  { feature: "non_production_events", label: "Events per month in other environments" },
  { feature: "team_members", label: "Team members" },
  { feature: "api_keys", label: "API keys" },
  { feature: "shared_links", label: "Shared dashboard links per website" },
  { feature: "require_mfa", label: "Require two-factor sign-in" },
];

const NUMBER = new Intl.NumberFormat("en-US");

/** What a plan includes of a feature, in words. */
export function describe(entitlement: Entitlement | undefined, countable: boolean): string {
  if (!entitlement?.included) return "Not included";
  if (!countable) return "Included";
  return entitlement.limit === null ? "Unlimited" : NUMBER.format(entitlement.limit);
}

/**
 * The plans side by side, one row per feature. With `prices` (plan id → price in words), a first row shows each
 * plan's monthly price.
 */
export function PlanTable({
  plans,
  caption = "What each plan includes",
  prices,
}: {
  plans: readonly Plan[];
  caption?: string;
  prices?: Readonly<Record<string, string>>;
}) {
  return (
    // Focusable and named, so a table wider than a phone can be scrolled with the keyboard.
    <div className="table-wrap" role="region" aria-label={caption} tabIndex={0}>
      <table>
        <caption className="muted">{caption}</caption>
        <thead>
          <tr>
            <th scope="col">Feature</th>
            {plans.map((plan) => (
              <th key={plan.id} scope="col">
                {plan.name}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {prices && (
            <tr>
              <th scope="row">Price per month</th>
              {plans.map((plan) => (
                <td key={plan.id}>{prices[plan.id] ?? "—"}</td>
              ))}
            </tr>
          )}
          {ROWS.map((row) => (
            <tr key={row.feature}>
              <th scope="row">{row.label}</th>
              {plans.map((plan) => (
                <td key={plan.id}>{describe(plan.entitlements[row.feature], row.feature !== "require_mfa")}</td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
