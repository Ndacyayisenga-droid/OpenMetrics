import type { Schemas } from "@openmetrics/api-client";
import { getCurrentOrganization } from "@/lib/data/sites";
import { getDataSource } from "@/lib/data/source";

/** The current organization's billing state for Billing & Usage, with its id; null without an organization. */
export interface BillingState {
  organizationId: string;
  billing: Schemas["Billing"];
  /** The invoices, for owners on a server that bills through Stripe; null if they could not be loaded or don't apply. */
  invoices: Schemas["Invoice"][] | null;
}

/** Loads the current organization's billing state; null without an organization or when it cannot be loaded. */
export async function getBillingState(): Promise<BillingState | null> {
  const organization = await getCurrentOrganization();
  if (!organization) return null;
  const source = await getDataSource();
  let billing: Schemas["Billing"];
  try {
    billing = await source.getBilling(organization.id);
  } catch {
    return null;
  }
  let invoices: Schemas["Invoice"][] | null = null;
  if (billing.enabled && billing.can_manage) {
    try {
      invoices = (await source.listInvoices(organization.id)).data;
    } catch {
      invoices = null;
    }
  }
  return { organizationId: organization.id, billing, invoices };
}
