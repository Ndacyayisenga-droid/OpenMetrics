import { cache } from "react";
import { ApiError, type Schemas } from "@openmetrics/api-client";
import { toWebsite } from "@/lib/data/mappers";
import { getDataSource } from "@/lib/data/source";
import type { Website } from "@/lib/data/types";
import { productionKey, snippetConfig, trackingSnippets, type TrackingSnippet } from "@/lib/tracking-snippet";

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

/**
 * The organization's sites with their installation status, for the Websites page. Cached per request. A status the
 * backend cannot read (a server error, for example while ClickHouse is down) shows as unknown on its card instead of
 * failing the page; other failures, such as an expired session, still fail it.
 */
export const getWebsites = cache(async (): Promise<Website[]> => {
  const sites = await getSites();
  const source = await getDataSource();
  const installations = await Promise.allSettled(sites.map((site) => source.getInstallation(site.id)));
  return sites.map((site, i) => {
    const installation = installations[i]!;
    if (installation.status === "fulfilled") return toWebsite(site, installation.value);
    if (installation.reason instanceof ApiError && installation.reason.status >= 500) return toWebsite(site, undefined);
    throw installation.reason;
  });
});

/**
 * A site with its tracking keys, for its settings page, or `undefined` when the user cannot see it
 * (the API answers `404 not_found` for sites of other organizations as for deleted ones).
 */
export const getSiteSettings = cache(
  async (siteId: string): Promise<{ site: Schemas["Site"]; trackingKeys: Schemas["TrackingKey"][] } | undefined> => {
    const source = await getDataSource();
    try {
      const [site, trackingKeys] = await Promise.all([source.getSite(siteId), source.listTrackingKeys(siteId)]);
      return { site, trackingKeys };
    } catch (error) {
      if (error instanceof ApiError && error.code === "not_found") return undefined;
      throw error;
    }
  },
);

/** The tracking snippets with the site's production key, or `null` when the site or its key cannot be found. */
export async function getTrackingSnippets(siteId: string): Promise<TrackingSnippet[] | null> {
  const key = productionKey((await getSiteSettings(siteId))?.trackingKeys ?? []);
  return key ? trackingSnippets(key, snippetConfig()) : null;
}
