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

/** The organization's sites, sorted by name. Cached per request. */
export const getSites = cache(async (): Promise<Schemas["Site"][]> => {
  const organization = await getCurrentOrganization();
  if (!organization) return [];
  return (await getDataSource()).listSites(organization.id);
});

/**
 * The selected site: the one named by the `site` URL parameter (src/lib/search-params.ts), or the
 * organization's first site when the parameter is missing or names no site of the organization.
 */
export const getCurrentSite = cache(async (selected?: string | null): Promise<Schemas["Site"] | undefined> => {
  const sites = await getSites();
  return sites.find((site) => site.id === selected) ?? sites[0];
});

/** The organization's sites with their installation status, for the Websites page. Cached per request. */
export const getWebsites = cache(async (): Promise<Website[]> => {
  const sites = await getSites();
  const source = await getDataSource();
  const installations = await Promise.all(sites.map((site) => source.getInstallation(site.id)));
  return sites.map((site, i) => toWebsite(site, installations[i]));
});
