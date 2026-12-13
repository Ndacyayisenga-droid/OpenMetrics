import { cache } from "react";
import type { Schemas } from "@openmetrics/api-client";
import { toWebsite } from "@/lib/data/mappers";
import { getDataSource } from "@/lib/data/source";
import type { Website } from "@/lib/data/types";

/**
 * The organization shown in the app: the user's first one. Phase 1 users have exactly one.
 * Cached per request.
 */
export const getCurrentOrganization = cache(async (): Promise<Schemas["Organization"] | undefined> => {
  const source = await getDataSource();
  const [organization] = await source.listOrganizations();
  return organization;
});

/**
 * The site shown on the dashboard: the organization's first site.
 *
 * TODO(P1-11, #41): read the selected site from the URL instead, and remove SitesProvider.
 */
export const getCurrentSite = cache(async (): Promise<Schemas["Site"] | undefined> => {
  const organization = await getCurrentOrganization();
  if (!organization) return undefined;
  const [site] = await (await getDataSource()).listSites(organization.id);
  return site;
});

/** The organization's sites for the Websites page and the site picker. Cached per request. */
export const getWebsites = cache(async (): Promise<Website[]> => {
  const organization = await getCurrentOrganization();
  if (!organization) return [];
  const source = await getDataSource();
  const [sites, usage] = await Promise.all([
    source.listSites(organization.id),
    // No range: the current month, so the layout needs no clock and can be prerendered.
    source.getUsage(organization.id, {}),
  ]);
  const installations = await Promise.all(sites.map((site) => source.getInstallation(site.id)));
  return sites.map((site, i) => toWebsite(site, installations[i], usage));
});
