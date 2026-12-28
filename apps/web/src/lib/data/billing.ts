import type { Schemas } from "@openmetrics/api-client";
import { getCurrentOrganization } from "@/lib/data/sites";
import { getDataSource } from "@/lib/data/source";

/** The current organization's billing state for Billing & Usage, with its id; null without an organization. */
export interface BillingState {
  organizationId: string;
  billing: Schemas["Billing"];
}

/** Loads the current organization's billing state; null without an organization or when it cannot be loaded. */
export async function getBillingState(): Promise<BillingState | null> {
  const organization = await getCurrentOrganization();
  if (!organization) return null;
  try {
    return { organizationId: organization.id, billing: await (await getDataSource()).getBilling(organization.id) };
  } catch {
    return null;
  }
}
