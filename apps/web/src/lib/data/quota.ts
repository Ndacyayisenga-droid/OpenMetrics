import type { Schemas } from "@openmetrics/api-client";
import { getCurrentOrganization } from "@/lib/data/sites";
import { getDataSource } from "@/lib/data/source";

/** The quota state a banner shows: the most severe of the organization's two scopes, if any is above normal. */
export interface QuotaNotice {
  state: "soft" | "grace" | "hard";
  /** Production events, or the events of every other environment. */
  scope: "production" | "non_production";
  events: number;
  allowance: number | null;
  /** When the grace period ends or ended (ISO), in grace and hard. */
  graceEndsAt: string | null;
  /** When events are accepted again (ISO), in hard. */
  refusedUntil: string | null;
}

const SEVERITY = { normal: 0, soft: 1, grace: 2, hard: 3 } as const;

/** The notice for a quota: the more severe scope wins, production when both are equal; null when both are normal. */
export function toQuotaNotice(quota: Schemas["Quota"]): QuotaNotice | null {
  const scopes = [
    ["production", quota.production],
    ["non_production", quota.non_production],
  ] as const;
  const [scope, worst] = scopes.reduce((a, b) => (SEVERITY[b[1].state] > SEVERITY[a[1].state] ? b : a));
  if (worst.state === "normal") return null;
  return {
    state: worst.state,
    scope,
    events: worst.events,
    allowance: worst.allowance,
    graceEndsAt: worst.grace_ends_at,
    refusedUntil: worst.refused_until,
  };
}

/**
 * The current organization's quota notice for the dashboard banner. A failure shows no banner rather than breaking the
 * page: the owners were emailed, and Billing & Usage shows the numbers.
 */
export async function getQuotaNotice(): Promise<QuotaNotice | null> {
  const organization = await getCurrentOrganization();
  if (!organization) return null;
  try {
    return toQuotaNotice(await (await getDataSource()).getQuota(organization.id));
  } catch {
    return null;
  }
}
