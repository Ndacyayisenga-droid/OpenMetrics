import "server-only";
import { cacheLife } from "next/cache";

/** What a plan includes of a feature: whether, and how much (null for no limit). */
export type Entitlement = { included: boolean; limit: number | null };

/** A plan as `GET /api/v1/public/plans` returns it. */
export type Plan = {
  id: string;
  name: string;
  entitlements: Record<
    "events" | "non_production_events" | "team_members" | "api_keys" | "shared_links" | "require_mfa",
    Entitlement
  >;
};

function isPlan(value: unknown): value is Plan {
  if (typeof value !== "object" || value === null) return false;
  const plan = value as Record<string, unknown>;
  return typeof plan.id === "string" && typeof plan.name === "string" && typeof plan.entitlements === "object"
    && plan.entitlements !== null;
}

/** The plans offered, cached for an hour (see {@link fetchPlans}). */
export async function loadPlans(backendUrl: string | null): Promise<Plan[] | null> {
  "use cache";
  cacheLife("hours");
  return fetchPlans(backendUrl);
}

/**
 * The plans offered, from the backend. Null when the backend is not configured or does not answer, so the page
 * says so instead of showing an empty table.
 */
export async function fetchPlans(backendUrl: string | null, send: typeof fetch = fetch): Promise<Plan[] | null> {
  if (!backendUrl) return null;
  try {
    const response = await send(`${backendUrl}/api/v1/public/plans`, {
      headers: { Accept: "application/json" },
      signal: AbortSignal.timeout(5_000),
    });
    if (!response.ok) return null;
    const body = (await response.json()) as { data?: unknown };
    return Array.isArray(body.data) ? body.data.filter(isPlan) : null;
  } catch {
    return null;
  }
}
