import "server-only";

import type { Schemas } from "@openmetrics/api-client";
import { getDataSource } from "@/lib/data/source";

/** What Settings → General shows of support access and suspensions (C9). */
export type SupportAccess = {
  organizationId: string;
  /** Owners grant and revoke access. */
  canGrant: boolean;
  /** The grants of the last 90 days, newest first; `null` for members who may not see them (editors, viewers). */
  grants: Schemas["SupportGrant"][] | null;
  /** Suspensions of event collection, those in force first; every member sees them. */
  suspensions: Schemas["Suspension"][];
  /** The organization's sites, to choose from and to name them. */
  sites: { id: string; name: string }[];
};

/** Loads the support access of the current organization; undefined without one. */
export async function getSupportAccess(organization: Schemas["Organization"] | undefined): Promise<SupportAccess | undefined> {
  if (!organization) return undefined;
  const source = await getDataSource();
  const canRead = organization.role === "owner" || organization.role === "admin";
  const [grants, suspensions, sites] = await Promise.all([
    canRead ? source.listSupportGrants(organization.id) : null,
    source.listSuspensions(organization.id),
    source.listSites(organization.id),
  ]);
  return {
    organizationId: organization.id,
    canGrant: organization.role === "owner",
    grants,
    suspensions,
    sites: sites.map((site) => ({ id: site.id, name: site.name })),
  };
}
