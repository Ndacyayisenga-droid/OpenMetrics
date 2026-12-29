import { cache } from "react";
import { cookies } from "next/headers";
import { ApiError, type Schemas } from "@openmetrics/api-client";
import { isoDate } from "@/lib/data/dates";
import { toWebsite } from "@/lib/data/mappers";
import { getDataSource } from "@/lib/data/source";
import { ORGANIZATION_COOKIE } from "@/lib/organization-cookie";
import type { Website } from "@/lib/data/types";
import { frameworkGuide, type FrameworkGuide } from "@/lib/onboarding-guide";
import type { Framework } from "@/lib/search-params";
import { t } from "@/lib/messages";
import { debugSnippet, packageApiUrl, productionKey, proxySetup, snippetConfig, trackingSnippets, type TrackingSnippet } from "@/lib/tracking-snippet";

/** The user's organizations, sorted by name, with their role in each. Cached per request. */
export const getOrganizations = cache(async (): Promise<Schemas["Organization"][]> =>
  (await getDataSource()).listOrganizations(),
);

/**
 * The organization shown in the app: the one chosen in the switcher (src/lib/organization-cookie.ts), or the user's
 * first one when none is chosen or the user is no longer a member of it. Cached per request.
 */
export const getCurrentOrganization = cache(async (): Promise<Schemas["Organization"] | undefined> => {
  const [organizations, chosen] = await Promise.all([getOrganizations(), chosenOrganizationId()]);
  return organizations.find((organization) => organization.id === chosen) ?? organizations[0];
});

async function chosenOrganizationId(): Promise<string | undefined> {
  return (await cookies()).get(ORGANIZATION_COOKIE)?.value;
}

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
 * The organization's sites with their installation status and billable events this month, for the Websites page.
 * Cached per request. A status or usage the backend cannot read (a server error, for example while ClickHouse is
 * down) shows as unknown on its card instead of failing the page; other failures, such as an expired session, still
 * fail it.
 */
export const getWebsites = cache(async (): Promise<Website[]> => {
  const [organization, sites] = await Promise.all([getCurrentOrganization(), getSites()]);
  const source = await getDataSource();
  const today = isoDate(new Date());
  const [[usage], installations] = await Promise.all([
    Promise.allSettled([organization && source.getUsage(organization.id, { from: `${today.slice(0, 7)}-01`, to: today })]),
    Promise.allSettled(sites.map((site) => source.getInstallation(site.id))),
  ]);
  const usageThisMonth = readable(usage!) ?? undefined;
  return sites.map((site, i) => toWebsite(site, readable(installations[i]!), usageThisMonth));
});

/** A result the page can do without: `undefined` when the backend could not read it (a server error). */
function readable<T>(result: PromiseSettledResult<T>): T | undefined {
  if (result.status === "fulfilled") return result.value;
  if (result.reason instanceof ApiError && result.reason.status >= 500) return undefined;
  throw result.reason;
}

/**
 * A site with its tracking keys, for its settings page, or `undefined` when the user cannot see it
 * (the API answers `404 not_found` for sites of other organizations as for deleted ones).
 */
export const getSiteSettings = cache(
  async (
    siteId: string,
  ): Promise<
    { site: Schemas["Site"]; trackingKeys: Schemas["TrackingKey"][]; privacy: Schemas["SitePrivacy"] } | undefined
  > => {
    const source = await getDataSource();
    try {
      const [site, trackingKeys, privacy] = await Promise.all([
        source.getSite(siteId),
        source.listTrackingKeys(siteId),
        source.getSitePrivacy(siteId),
      ]);
      return { site, trackingKeys, privacy };
    } catch (error) {
      if (error instanceof ApiError && error.code === "not_found") return undefined;
      throw error;
    }
  },
);

/**
 * The tracking snippets with the site's production key, and `data-dnt` when the site honours Do-Not-Track, or `null`
 * when the site or its key cannot be found.
 */
export async function getTrackingSnippets(siteId: string): Promise<TrackingSnippet[] | null> {
  const settings = await getSiteSettings(siteId);
  const key = productionKey(settings?.trackingKeys ?? []);
  if (!key) return null;
  // The debug build and the first-party proxy's snippet carry this release's file and integrity, which the
  // documentation site cannot show, so they are tabs here (docs-site/content/developers/debugging.md, integrate/proxy.md).
  return [
    ...trackingSnippets(key, snippetConfig(), { dnt: settings?.privacy.respect_dnt }),
    { id: "debug", label: t("devPage.snippetDebug"), code: debugSnippet(key) },
    { id: "proxy", label: t("devPage.snippetProxy"), code: proxySetup(key).snippet },
  ];
}

/** What onboarding needs to install the script: the guide for `framework` and the key it carries. */
export interface InstallGuide {
  key: string;
  guide: FrameworkGuide;
  /** The origin the script is loaded from, which a Content Security Policy must allow. */
  scriptOrigin: string;
}

/**
 * Onboarding's guide for installing the script with `framework`, with the site's production key, or `null` when the
 * site or its key cannot be found.
 */
export async function getInstallGuide(siteId: string, framework: Framework): Promise<InstallGuide | null> {
  const settings = await getSiteSettings(siteId);
  const key = productionKey(settings?.trackingKeys ?? []);
  if (!key) return null;
  const snippet = snippetConfig();
  const guide = frameworkGuide(framework, key, { snippet, options: { dnt: settings?.privacy.respect_dnt }, api: packageApiUrl() });
  return { key, guide, scriptOrigin: new URL(snippet.scriptUrl).origin };
}
