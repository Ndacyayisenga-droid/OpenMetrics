import { createLoader, createParser, parseAsNativeArrayOf, parseAsString, parseAsStringLiteral } from "nuqs/server";

// URL state shared by server and client components (docs/ARCHITECTURE.md, section 5.7).

/**
 * `?site=<id>`: the selected site. Changing it reloads the page's server data (`shallow: false`), so
 * every page shows the new site.
 */
export const siteParser = parseAsString.withOptions({ shallow: false });

/** Reads `?site=` from a page's `searchParams`. */
export const loadSiteParam = createLoader({ site: siteParser });

/** The funnel shown on the Funnels page (`?funnel=`); without one, or with an unknown one, the first. */
export const funnelParser = parseAsString.withOptions({ shallow: false });

export const loadFunnelParam = createLoader({ funnel: funnelParser });

/** The environment every site has; the stats pages show it without `?environment=`. */
export const DEFAULT_ENVIRONMENT = "production";

/**
 * `?environment=<name>`: the environment whose data the stats pages show (contracts/openapi.yaml, `Environment`).
 * Changing it reloads the page's server data. Without one, or with one the site does not have, production.
 */
export const environmentParser = parseAsString.withOptions({ shallow: false });

/** Reads `?environment=` from a page's `searchParams`. */
export const loadEnvironmentParam = createLoader({ environment: environmentParser });

/** `?event=<name>`: the only event name the Event Explorer lists and streams; all names without it. */
export const explorerEventParser = parseAsString.withOptions({ shallow: false });

/**
 * The Event Explorer's other filters: `?path=`, `?country=`, `?property=` (`name:value`) and `?window=` (1h, 24h or
 * 7d); src/lib/explorer-filters.ts checks them.
 */
export const explorerFilterParsers = {
  path: parseAsString.withOptions({ shallow: false }),
  country: parseAsString.withOptions({ shallow: false }),
  property: parseAsString.withOptions({ shallow: false }),
  window: parseAsString.withOptions({ shallow: false }),
};

/** Reads the Event Explorer's `?event=` and filters from its `searchParams`. */
export const loadExplorerParams = createLoader({ event: explorerEventParser, ...explorerFilterParsers });

/** The frameworks onboarding has a guide for (`?framework=`), in the picker's order. */
export const FRAMEWORKS = ["html", "react", "next", "vue", "cms", "server"] as const;

export type Framework = (typeof FRAMEWORKS)[number];

/** `?framework=`: the guide onboarding shows for installing the script; plain HTML without it. */
export const frameworkParser = parseAsStringLiteral(FRAMEWORKS).withDefault("html").withOptions({ shallow: false });

/** Reads onboarding's `?site=` and `?framework=` from its `searchParams`. */
export const loadOnboardingParams = createLoader({ site: siteParser, framework: frameworkParser });

/** The ranges of the data-quality view, in UTC days including today; diagnostics are kept for 14 days. */
export const QUALITY_DAYS = ["1", "7", "14"] as const;

/** `?days=1|7|14`: the data-quality view's range; 7 without it. */
export const qualityDaysParser = parseAsStringLiteral(QUALITY_DAYS).withDefault("7").withOptions({ shallow: false });

/** Reads the data-quality view's `?days=` from its `searchParams`. */
export const loadQualityParams = createLoader({ days: qualityDaysParser });

/** The `environment` parameter of a stats request: left out for production, which the API reads by default. */
export function toEnvironmentQuery(environment: string | null): { environment?: string } {
  return environment && environment !== DEFAULT_ENVIRONMENT ? { environment } : {};
}

/**
 * The query without an environment the site does not have, so a stale `?environment=` (another site, a link) shows
 * production instead of failing the page.
 */
export function forSite<Q extends { environment?: string }>(query: Q, site: { environments: string[] } | undefined): Q {
  if (!query.environment || site?.environments.includes(query.environment)) return query;
  const rest = { ...query };
  delete rest.environment;
  return rest;
}

/** `href` with the selected site, and the environment if not production, kept, so navigating does not lose them. */
export function withSite(href: string, site: string | null, environment?: string | null): string {
  const params = new URLSearchParams();
  if (site) params.set("site", site);
  if (environment && environment !== DEFAULT_ENVIRONMENT) params.set("environment", environment);
  const query = params.toString();
  return query ? `${href}?${query}` : href;
}

/** The range presets of the stats API (`RangePreset` in contracts/openapi.yaml), in the picker's order. */
export const RANGE_PRESETS = ["today", "yesterday", "7d", "30d", "90d", "month", "last_month", "custom"] as const;

export type RangePreset = (typeof RANGE_PRESETS)[number];

/** The range without `?range=`, and for a custom range whose dates are missing or out of order. */
export const DEFAULT_RANGE = "30d" satisfies RangePreset;

const ISO_DATE = /^\d{4}-\d{2}-\d{2}$/;

/** Whether `value` is a real calendar date written as YYYY-MM-DD. */
export function isIsoDate(value: string): boolean {
  if (!ISO_DATE.test(value)) return false;
  const date = new Date(`${value}T00:00:00Z`);
  return !Number.isNaN(date.getTime()) && date.toISOString().startsWith(value);
}

/** A date as YYYY-MM-DD; anything else reads as absent. */
const parseAsIsoDate = createParser({
  parse: (value: string) => (isIsoDate(value) ? value : null),
  serialize: (value: string) => value,
});

/**
 * `?range=<preset>`, with `?from=` and `?to=` for `custom`. Changing them reloads the page's server data. The default
 * range is left out of the URL.
 */
export const rangeParsers = {
  range: parseAsStringLiteral(RANGE_PRESETS).withDefault(DEFAULT_RANGE).withOptions({ shallow: false }),
  from: parseAsIsoDate.withOptions({ shallow: false }),
  to: parseAsIsoDate.withOptions({ shallow: false }),
};

/** Reads `?range=`, `?from=` and `?to=` from a page's `searchParams`. */
export const loadRangeParams = createLoader(rangeParsers);

/**
 * `?filter=<dimension:operator:value>`, repeated for each filter (src/lib/filters.ts). Changing them reloads the
 * page's server data.
 */
export const filterParser = parseAsNativeArrayOf(parseAsString).withOptions({ shallow: false });

/** Reads the `?filter=` parameters from a page's `searchParams`. */
export const loadFilterParams = createLoader({ filter: filterParser });

/**
 * The range of a stats request: a preset, or a custom range with both dates; with the filters, if any, as the stats
 * API's `filter` parameters, and the environment, if not production.
 */
export type RangeQuery = (
  | { range: Exclude<RangePreset, "custom"> }
  | { range: "custom"; from: string; to: string }
) & { filter?: string[]; environment?: string };

/**
 * The stats request for the URL's range. A custom range without both dates, or with `from` after `to`, falls back to
 * the default range; the API checks the rest (no future dates, the retention period).
 */
export function toRangeQuery(params: { range: RangePreset; from: string | null; to: string | null }): RangeQuery {
  if (params.range !== "custom") return { range: params.range };
  const { from, to } = params;
  return from && to && from <= to ? { range: "custom", from, to } : { range: DEFAULT_RANGE };
}

/** Whether the range is one local day, which the dashboard shows by the hour. */
export function isSingleDay(query: RangeQuery): boolean {
  return query.range === "today" || query.range === "yesterday" || (query.range === "custom" && query.from === query.to);
}

/** The comparisons of the stats API (`compare` in contracts/openapi.yaml), and none, in the picker's order. */
export const COMPARE_MODES = ["previous_period", "previous_year", "custom", "none"] as const;

export type CompareMode = (typeof COMPARE_MODES)[number];

/** The comparison without `?compare=`, and for a custom one whose dates are missing or out of order. */
export const DEFAULT_COMPARE = "previous_period" satisfies CompareMode;

/**
 * `?compare=<mode>`, with `?compare_from=` and `?compare_to=` for `custom`. Changing them reloads the page's server
 * data. The default comparison is left out of the URL.
 */
export const compareParsers = {
  compare: parseAsStringLiteral(COMPARE_MODES).withDefault(DEFAULT_COMPARE).withOptions({ shallow: false }),
  compare_from: parseAsIsoDate.withOptions({ shallow: false }),
  compare_to: parseAsIsoDate.withOptions({ shallow: false }),
};

/** Reads `?compare=`, `?compare_from=` and `?compare_to=` from a page's `searchParams`. */
export const loadCompareParams = createLoader(compareParsers);

/** What Reports → Acquisition counts: pageviews by their own source, or visits by their first event's. */
export const ACQUISITION_COUNTS = ["pageviews", "visits"] as const;

export type AcquisitionCount = (typeof ACQUISITION_COUNTS)[number];

/** `?count=`: Reports → Acquisition's count; changing it reloads the page's server data. */
export const acquisitionCountParser = parseAsStringLiteral(ACQUISITION_COUNTS)
  .withDefault("pageviews")
  .withOptions({ shallow: false });

/** Reads `?count=` from a page's `searchParams`. */
export const loadAcquisitionCountParam = createLoader({ count: acquisitionCountParser });

/** The comparison parameters of a stats request: none, a comparison, or a custom one with both dates. */
export type CompareQuery =
  | Record<string, never>
  | { compare: "previous_period" | "previous_year" }
  | { compare: "custom"; compare_from: string; compare_to: string };

/**
 * The comparison of a stats request for the URL's comparison. A custom one without both dates, or with
 * `compare_from` after `compare_to`, falls back to the default; the API checks the rest.
 */
export function toCompareQuery(params: {
  compare: CompareMode;
  compare_from: string | null;
  compare_to: string | null;
}): CompareQuery {
  if (params.compare === "none") return {};
  if (params.compare !== "custom") return { compare: params.compare };
  const { compare_from: from, compare_to: to } = params;
  return from && to && from <= to ? { compare: "custom", compare_from: from, compare_to: to } : { compare: DEFAULT_COMPARE };
}
