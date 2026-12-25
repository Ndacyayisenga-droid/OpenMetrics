import type { Schemas } from "@openmetrics/api-client";
import { getCurrentOrganization } from "@/lib/data/sites";
import { getDataSource } from "@/lib/data/source";

/** The API keys panel's data: the organization the keys belong to, and its keys without their secrets. */
export interface ApiKeysData {
  organizationId: string;
  keys: Schemas["ApiKey"][];
}

/** The current organization's API keys, or null without an organization. */
export async function getApiKeys(): Promise<ApiKeysData | null> {
  const organization = await getCurrentOrganization();
  if (!organization) return null;
  return { organizationId: organization.id, keys: await (await getDataSource()).listApiKeys(organization.id) };
}
