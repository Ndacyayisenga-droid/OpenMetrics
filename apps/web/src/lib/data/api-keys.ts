import type { Schemas } from "@openmetrics/api-client";
import { getCurrentOrganization } from "@/lib/data/sites";
import { getDataSource } from "@/lib/data/source";
import { roleAccess } from "@/lib/roles";

/** The API keys panel's data: the organization the keys belong to, and its keys without their secrets. */
export interface ApiKeysData {
  organizationId: string;
  keys: Schemas["ApiKey"][];
  /** Whether the caller's role may create, rotate and revoke keys. */
  canManage: boolean;
}

/** The current organization's API keys, or null without an organization. */
export async function getApiKeys(): Promise<ApiKeysData | null> {
  const organization = await getCurrentOrganization();
  if (!organization) return null;
  return {
    organizationId: organization.id,
    keys: await (await getDataSource()).listApiKeys(organization.id),
    canManage: roleAccess(organization.role).canManageSite,
  };
}
