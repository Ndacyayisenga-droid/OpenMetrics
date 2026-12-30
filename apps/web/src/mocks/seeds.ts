import { operationExamples, type Schemas } from "@openmetrics/api-client";
import type { SeedRequest, SeedResolvers } from "@/mocks/handlers";
import { listDiagnostics, listExplorerEvents } from "@/mocks/explorer";
import { schemaSeeds } from "@/mocks/schemas";

/**
 * Seeds for the mock API: the prototype's data, in the shapes of contracts/openapi.yaml. They
 * replace the contract's example responses for the operations the Phase 1 pages show, so the
 * prototype stays rich (30 days of traffic, several countries). Every other operation answers
 * with the contract's example. The data is fixed in December 2026.
 */

/** Daily unique visitors and pageviews for 1 to 31 December. The Reports page uses them too. */
export const visitorSeries = [
  5200, 6800, 7600, 7900, 7400, 7000, 7200, 8800, 10900, 12400, 11800, 10400,
  9800, 9600, 10900, 13600, 15600, 15300, 14700, 15800, 15400, 17900, 21800,
  23600, 23900, 24800, 27600, 31200, 34284, 32600, 27500,
];
export const pageviewSeries = [
  9400, 11200, 12100, 11300, 10800, 11900, 13400, 16300, 18200, 17900, 16100,
  15600, 15800, 17200, 20400, 23100, 23600, 22400, 23800, 23300, 24100, 27800,
  29900, 30200, 31100, 32400, 34600, 37100, 38300, 36400, 32800,
];

const organizationId = "0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80";
const siteId = "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01";
const timezone = "Europe/Berlin";

const user: Schemas["User"] = {
  id: "0193b9e8-3c2a-7b10-8a21-9f0e1d2c3b4a",
  email: "noah@example.com",
  display_name: "Noah Tayebwa",
  locale: "en",
  account_management_url: "https://auth.open-metrics.com/ui/console/users/me",
  // Not accepted yet, so /terms shows the form; nothing else asks in fixture mode (the backend's 403 does).
  terms: { version: "2027-01-15", accepted_at: null },
  created_at: "2026-12-10T08:55:00Z",
};

const organization: Schemas["Organization"] = {
  id: organizationId,
  name: "Open Metrics",
  role: "owner",
  require_mfa: false,
  created_at: "2026-12-10T08:55:00Z",
};

const clientOrganization: Schemas["Organization"] = {
  id: "0193c2a0-1b2c-7d3e-8f4a-5b6c7d8e9f01",
  name: "Riverside Bakery",
  role: "admin",
  require_mfa: false,
  created_at: "2026-12-28T12:00:00Z",
};

const site: Schemas["Site"] = {
  id: siteId,
  organization_id: organizationId,
  name: "Open Metrics",
  timezone,
  reporting_currency: "EUR",
  personal_data_guard: "warn",
  retention_months: 24,
  hostnames: ["open-metrics.com"],
  environments: ["production", "staging"],
  created_at: "2026-12-10T09:00:00Z",
  updated_at: "2026-12-10T09:00:00Z",
};

const installation: Schemas["Installation"] = {
  status: "receiving",
  first_event_at: "2026-12-10T09:12:40Z",
  last_event_at: "2026-12-31T21:58:02Z",
  events_last_24_hours: 31_420,
  checked_at: "2026-12-31T22:00:00Z",
};

/** The mock's today in the site's timezone: the stats ranges end here, as the API's do. */
const today = "2026-12-31";

const isoDate = (date: Date) => date.toISOString().slice(0, 10);
const addDays = (date: string, days: number) =>
  isoDate(new Date(Date.UTC(+date.slice(0, 4), +date.slice(5, 7) - 1, +date.slice(8, 10) + days)));
const firstOfMonth = (date: string, monthsBack = 0) =>
  isoDate(new Date(Date.UTC(+date.slice(0, 4), +date.slice(5, 7) - 1 - monthsBack, 1)));
const daysBetween = (from: string, to: string) => (Date.parse(to) - Date.parse(from)) / 86_400_000 + 1;

/** The range of a stats request, resolved as the API does (StatsRange in the backend), or undefined if invalid. */
function resolveRange(query: URLSearchParams): Schemas["ResolvedRange"] | undefined {
  const preset = (query.get("range") ?? "30d") as Schemas["RangePreset"];
  const presets: Record<Exclude<Schemas["RangePreset"], "custom">, [string, string]> = {
    today: [today, today],
    yesterday: [addDays(today, -1), addDays(today, -1)],
    "7d": [addDays(today, -6), today],
    "30d": [addDays(today, -29), today],
    "90d": [addDays(today, -89), today],
    month: [firstOfMonth(today), today],
    last_month: [firstOfMonth(today, 1), addDays(firstOfMonth(today), -1)],
  };
  const [from, to] =
    preset === "custom" ? [query.get("from") ?? "", query.get("to") ?? ""] : (presets[preset] ?? ["", ""]);
  if (!from || !to || from > to || to > today) return undefined;
  return { preset, from, to, timezone, days: daysBetween(from, to) };
}

/** A date one year earlier; 29 February becomes 28 February, as the API does. */
const yearEarlier = (date: string) => {
  const shifted = `${+date.slice(0, 4) - 1}${date.slice(4)}`;
  return isIso(shifted) ? shifted : `${shifted.slice(0, 8)}28`;
};
const isIso = (date: string) => isoDate(new Date(`${date}T00:00:00Z`)) === date;

/**
 * The comparison range of a stats request, resolved as the API does (StatsRange.comparison in the backend, without its
 * retention check): null without `compare`, undefined if invalid.
 */
function resolveComparison(range: Schemas["ResolvedRange"], query: URLSearchParams): Schemas["ResolvedRange"] | null | undefined {
  const compare = query.get("compare");
  if (!compare) return null;
  const custom = [query.get("compare_from") ?? "", query.get("compare_to") ?? ""] as const;
  const dates: Record<string, readonly [string, string]> = {
    previous_period: [addDays(range.from, -range.days), addDays(range.from, -1)],
    previous_year: [yearEarlier(range.from), yearEarlier(range.to)],
    custom,
  };
  const [from, to] = dates[compare] ?? ["", ""];
  if (!from || !to || from > to || to > today) return undefined;
  return { preset: "custom", from, to, timezone, days: daysBetween(from, to) };
}

/**
 * Daily unique visitors and pageviews on a date: December from the series, each month before it 15% lower than the
 * next, so the dashboard's change values are positive. Visits are a quarter more than visitors, and 41% of them bounce.
 */
function dailyTotals(date: string) {
  const months = (2026 - +date.slice(0, 4)) * 12 + (12 - +date.slice(5, 7));
  const scale = 0.85 ** months;
  const index = +date.slice(8, 10) - 1;
  const visitors = Math.round(visitorSeries[index] * scale);
  const pageviews = Math.round(pageviewSeries[index] * scale);
  const visits = Math.round(visitors * 1.25);
  return { visitors, pageviews, custom_events: Math.round(pageviews * 0.034), visits, bounces: Math.round(visits * 0.41) };
}

/** A share from 0 to 1 with three decimals, as the API rounds bounce rate; undefined without visits. */
const share = (part: number, whole: number) => (whole ? Math.round((part / whole) * 1000) / 1000 : undefined);

const datesOf = (range: Schemas["ResolvedRange"]) =>
  Array.from({ length: range.days }, (_, i) => addDays(range.from, i));

function aggregate(range: Schemas["ResolvedRange"]): Schemas["StatsAggregate"] {
  const days = datesOf(range).map(dailyTotals);
  const sum = (key: keyof ReturnType<typeof dailyTotals>) => days.reduce((total, d) => total + d[key], 0);
  const visitors = sum("visitors");
  const visits = sum("visits");
  return {
    site_id: siteId,
    environment: "production",
    range,
    results: {
      visitors: { value: visitors },
      average_daily_visitors: { value: Math.round((visitors / range.days) * 10) / 10 },
      pageviews: { value: sum("pageviews") },
      custom_events: { value: sum("custom_events") },
      visits: { value: visits },
      bounce_rate: { value: share(sum("bounces"), visits) ?? null },
      visit_duration: { value: visits ? 154 : null },
      views_per_visit: { value: visits ? Math.round((sum("pageviews") / visits) * 100) / 100 : null },
    },
  };
}

/** Berlin's offset in December, the month the mock's data is about. */
const OFFSET = "+01:00";

/** Hourly share of a day's traffic: quiet at night, busiest in the afternoon; the 24 shares add up to 1. */
const hourlyWeights = Array.from({ length: 24 }, (_, hour) => 1 + Math.sin(((hour - 9) / 24) * 2 * Math.PI));
const weightSum = hourlyWeights.reduce((a, b) => a + b, 0);

function timeseries(range: Schemas["ResolvedRange"], interval: Schemas["StatsTimeseries"]["interval"]): Schemas["StatsTimeseries"] {
  const points = datesOf(range).flatMap((date) => {
    const { bounces, ...totals } = dailyTotals(date);
    const bounce_rate = share(bounces, totals.visits);
    if (interval === "day") return [{ start: `${date}T00:00:00${OFFSET}`, ...totals, bounce_rate }];
    return hourlyWeights.map((weight, hour) => ({
      start: `${date}T${String(hour).padStart(2, "0")}:00:00${OFFSET}`,
      visitors: Math.round((totals.visitors * weight) / weightSum),
      pageviews: Math.round((totals.pageviews * weight) / weightSum),
      custom_events: Math.round((totals.custom_events * weight) / weightSum),
      visits: Math.round((totals.visits * weight) / weightSum),
      bounce_rate,
    }));
  });
  return { site_id: siteId, environment: "production", range, interval, points };
}

const row = (value: string | null, visitors: number, pageviews: number): Schemas["BreakdownRow"] => ({
  value,
  visitors,
  pageviews,
});

const breakdownRows: Record<Schemas["Dimension"], Schemas["BreakdownRow"][]> = {
  page: [row("/", 1710, 3420), row("/docs", 1050, 2110), row("/pricing", 840, 1670), row("/blog", 730, 1460), row("/about", 670, 1340)],
  country: [
    row("US", 3240, 5900),
    row("DE", 1870, 3400),
    row("GB", 1210, 2200),
    row("CA", 890, 1600),
    row("FR", 800, 1450),
    row("IN", 760, 1380),
    row("KE", 640, 1160),
    row("BR", 590, 1070),
  ],
  region: [
    row("California, US", 1150, 2090),
    row("Berlin, DE", 820, 1490),
    row("England, GB", 790, 1430),
    row("New York, US", 610, 1110),
    row("Ontario, CA", 480, 870),
    row("Nairobi County, KE", 450, 820),
    row(null, 380, 690),
  ],
  city: [
    row("Berlin, Berlin, DE", 820, 1490),
    row("San Francisco, California, US", 640, 1160),
    row("London, England, GB", 610, 1110),
    row("New York, New York, US", 530, 960),
    row(null, 520, 940),
    row("Nairobi, Nairobi County, KE", 420, 760),
    row("Toronto, Ontario, CA", 390, 710),
  ],
  device: [row("desktop", 6230, 11300), row("mobile", 3410, 6200), row("tablet", 360, 650)],
  referrer: [row(null, 2870, 5200), row("google.com", 2950, 5400), row("github.com", 1290, 2350), row("news.ycombinator.com", 810, 1480), row("mastodon.social", 560, 1020)],
  source: [row("google.com", 2950, 5400), row(null, 2870, 5200), row("github.com", 1290, 2350), row("newsletter", 920, 1670), row("news.ycombinator.com", 810, 1480)],
  channel: [
    row("organic_search", 3410, 6200),
    row("direct", 2870, 5200),
    row("referral", 2100, 3830),
    row("email", 920, 1670),
    row("social", 560, 1020),
    row("paid", 140, 250),
  ],
  medium: [row(null, 8940, 16230), row("email", 920, 1670), row("cpc", 140, 250)],
  campaign: [row(null, 8940, 16230), row("december-launch", 760, 1380), row("weekly-digest", 160, 290), row("brand-search", 140, 250)],
  term: [row(null, 9860, 17900), row("privacy analytics", 140, 250)],
  content: [row(null, 9080, 16480), row("header-link", 540, 980), row("footer-link", 380, 690)],
  browser: [row("Chrome", 5120, 9300), row("Safari", 2670, 4850), row("Firefox", 1240, 2250), row("Edge", 710, 1290), row(null, 260, 460)],
  os: [row("Windows", 3790, 6880), row("macOS", 2440, 4430), row("Android", 1980, 3600), row("iOS", 1560, 2830), row("Linux", 230, 410)],
};

/**
 * The pages of the last 30 days' visits: page, entries, bounces, exits, pageviews, seconds to the next pageview and
 * average scroll depth in percent.
 */
const pageRows: [page: string, entries: number, bounces: number, exits: number, pageviews: number, timeOnPage: number | null, scrollDepth: number | null][] = [
  ["/", 5120, 2150, 3010, 7400, 42, 46],
  ["/docs", 2210, 640, 2480, 4890, 96, 71],
  ["/pricing", 1340, 520, 1720, 3110, 71, 63],
  ["/blog", 980, 610, 1050, 1620, 133, 82],
  ["/about", 350, 190, 740, 1010, null, null],
];

/** The pages of the visits in the range, sorted as asked; other ranges get the 30-day rows scaled by their visitors. */
function pages(range: Schemas["ResolvedRange"], sort: Schemas["PageSort"]): Schemas["StatsPages"] {
  const scale = aggregate(range).results.visitors!.value / thirtyDayVisitors;
  const rows = pageRows
    .map(([page, entries, bounces, exits, pageviews, timeOnPage, scrollDepth]) => ({
      page,
      entries: Math.round(entries * scale),
      bounce_rate: entries ? Math.round((bounces / entries) * 1000) / 1000 : null,
      exits: Math.round(exits * scale),
      pageviews: Math.round(pageviews * scale),
      time_on_page: timeOnPage,
      scroll_depth: scrollDepth,
    }))
    .sort((a, b) => b[sort] - a[sort] || b.pageviews - a.pageviews || a.page.localeCompare(b.page));
  return { site_id: siteId, environment: "production", range, sort, rows, next_cursor: null };
}

/** Each event name's part of the custom events, and the visitors per event of that name. */
const eventNames: [name: string, share: number, visitorsPerEvent: number][] = [
  ["signup", 0.38, 0.92],
  ["button_click", 0.31, 0.64],
  ["download", 0.17, 0.81],
  ["purchase", 0.09, 0.97],
  ["newsletter", 0.05, 0.99],
];

/** Custom events by name over the range; the shares split the custom events of the aggregate. */
function events(range: Schemas["ResolvedRange"]): Schemas["StatsEvents"] {
  const total = aggregate(range).results.custom_events!.value;
  const rows = eventNames.map(([name, share, visitorsPerEvent]) => {
    const count = Math.round(total * share);
    return { name, custom_events: count, visitors: Math.round(count * visitorsPerEvent) };
  });
  return { site_id: siteId, environment: "production", range, rows, next_cursor: null };
}

/** Billable events per month (December up to the 12th, the last day the ledger has closed). */
const monthlyUsage: [month: string, daysInLedger: number, events: number][] = [
  ["2026-08", 31, 520_000],
  ["2026-09", 30, 600_000],
  ["2026-10", 31, 650_000],
  ["2026-11", 30, 690_000],
  ["2026-12", 12, 640_000],
];

const usageDays = monthlyUsage.flatMap(([month, count, total]) =>
  Array.from({ length: count }, (_, i) => ({
    date: `${month}-${String(i + 1).padStart(2, "0")}`,
    // Spread the total evenly; the first days take the remainder.
    billable_events: Math.floor(total / count) + (i < total % count ? 1 : 0),
    duplicate_events: 40 + (i % 7),
    rejected_events: 110 + (i % 5) * 3,
  })),
);
/** Usage for the requested UTC dates; without a range, December 2026 (the API's default is the current month). */
function usage({ from = "2026-12-01", to = "2026-12-31" }: { from?: string; to?: string }): Schemas["Usage"] {
  const days = usageDays.filter((day) => day.date >= from && day.date <= to);
  const sum = (key: "billable_events" | "duplicate_events" | "rejected_events") =>
    days.reduce((total, day) => total + day[key], 0);
  const totals = {
    billable_events: sum("billable_events"),
    duplicate_events: sum("duplicate_events"),
    rejected_events: sum("rejected_events"),
  };
  return {
    organization_id: organizationId,
    from,
    to,
    ledger_complete_through: days.at(-1)?.date ?? null,
    totals,
    days,
    sites: totals.billable_events ? [{ site_id: siteId, site_name: site.name, ...totals }] : [],
    current_period: currentPeriod,
  };
}

/** December 2026 up to the 12th on early access: no limits; 640,000 billable events, 40,000 of them in staging. */
const currentPeriod: Schemas["UsagePeriod"] = {
  starts_on: "2026-12-01",
  ends_on: "2026-12-31",
  complete_through: "2026-12-12",
  plan: { id: "early_access", name: "Early access" },
  production_events: 600_000,
  non_production_events: 40_000,
  production_allowance: null,
  non_production_allowance: null,
  production_forecast: 1_550_000,
};

const thirtyDayVisitors = aggregate(resolveRange(new URLSearchParams({ range: "30d" }))!).results.visitors!.value;

/** A `filter` parameter of a stats request, `dimension:operator:value`, or undefined if it is not one. */
function readFilter(text: string): { dimension: Schemas["Dimension"]; operator: string; value: string } | undefined {
  const [dimension, operator, ...rest] = text.split(":");
  const value = rest.join(":");
  if (!(dimension in breakdownRows) || !operator || !value) return undefined;
  return { dimension: dimension as Schemas["Dimension"], operator, value };
}

/** Whether a breakdown value matches a filter, as the API compares them (contains ignores case). */
function matches(filter: { operator: string; value: string }, value: string | null): boolean {
  const contains = value !== null && value.toLowerCase().includes(filter.value.toLowerCase());
  switch (filter.operator) {
    case "is":
      return value === filter.value;
    case "is_not":
      return value !== filter.value;
    case "contains":
      return contains;
    case "does_not_contain":
      return !contains;
    default:
      return false;
  }
}

/**
 * The mock's stand-in for filters: the share of visitors left after them, each filter keeping the share of its
 * dimension's 30-day breakdown rows it matches (filters on different dimensions as if independent). `except` leaves
 * out the filters on one dimension, whose breakdown is filtered row by row instead.
 */
function filterShare(query: URLSearchParams, except?: Schemas["Dimension"]): number {
  return query
    .getAll("filter")
    .map(readFilter)
    .filter((filter) => filter !== undefined && filter.dimension !== except)
    .reduce((product, filter) => {
      const rows = breakdownRows[filter!.dimension];
      const total = rows.reduce((sum, r) => sum + r.visitors, 0);
      const kept = rows.filter((r) => matches(filter!, r.value)).reduce((sum, r) => sum + r.visitors, 0);
      return total ? product * (kept / total) : product;
    }, 1);
}

const COUNT_KEYS = new Set([
  "visitors",
  "pageviews",
  "custom_events",
  "visits",
  "entries",
  "exits",
  "average_daily_visitors",
  "visitors_now",
]);

/** The response with every count multiplied by `factor`: a filtered response of the mock. */
function scaleCounts<T>(response: T, factor: number): T {
  if (factor === 1) return response;
  const scale = (key: string, value: number) =>
    key === "average_daily_visitors" ? Math.round(value * factor * 10) / 10 : Math.round(value * factor);
  const walk = (node: unknown, key = ""): unknown => {
    if (Array.isArray(node)) return node.map((item) => walk(item));
    if (typeof node === "number") return COUNT_KEYS.has(key) ? scale(key, node) : node;
    if (node && typeof node === "object") {
      return Object.fromEntries(
        Object.entries(node).map(([k, v]) =>
          COUNT_KEYS.has(k) && v && typeof v === "object" && "value" in v && typeof v.value === "number"
            ? [k, { ...v, value: scale(k, v.value) }]
            : [k, walk(v, k)],
        ),
      );
    }
    return node;
  };
  return walk(response) as T;
}

/** The staging environment's share of production's counts: a few test visits. */
const STAGING_SHARE = 0.002;

/**
 * A stats seed for the requested environment (`?environment=`, production if omitted): an environment the site does
 * not have answers 404, as the API does; staging gets production's response with its counts scaled down.
 */
function inEnvironment<T extends object>(
  resolve: (request: SeedRequest) => T | undefined,
): (request: SeedRequest) => T | undefined {
  return (request) => {
    const environment = request.query.get("environment") ?? "production";
    if (!site.environments.includes(environment)) return undefined;
    const response = resolve(request);
    if (!response || environment === "production") return response;
    const scaled = scaleCounts(response, STAGING_SHARE);
    return "environment" in scaled ? ({ ...scaled, environment } as T) : scaled;
  };
}

export const trackingKeys: Schemas["TrackingKey"][] = [
  // The contract's example key (TrackingKeyList), which the snippet tests expect.
  { environment: "production", key: "om_pk_7Hq2Lx9RtV4mNc8Ws3Jd", created_at: "2026-12-13T09:30:00Z", previous_key: null },
  { environment: "staging", key: "om_pk_K2wP8sQd4Lm7Xr9Tb3Vn6Hc5Jy1Fg0Za", created_at: "2026-12-12T10:00:00Z", previous_key: null },
];

/** Per operation, a response built from the request; see SeedResolvers. */
export const seeds: SeedResolvers = {
  getMe: () => user,
  // A second organization, where the user is an admin, for the organization switcher; sorted after the first, which
  // the app shows by default. Its ID is the contract's example of a created organization, so creating one in the mock
  // shows it.
  listOrganizations: () => ({ data: [organization, clientOrganization], next_cursor: null }),
  getOrganization: ({ params }) =>
    [organization, clientOrganization].find((candidate) => candidate.id === params.organization_id),
  // Seeds cannot read the request body: the change answered is the contract's example, requiring two-factor authentication.
  updateOrganization: ({ params }) => {
    const found = [organization, clientOrganization].find((candidate) => candidate.id === params.organization_id);
    return found && { ...found, require_mfa: true };
  },
  listSites: ({ params }) => ({ data: params.organization_id === organizationId ? [site] : [], next_cursor: null }),
  getSite: ({ params }) => (params.site_id === siteId ? site : undefined),
  getInstallation: ({ params }) => (params.site_id === siteId ? installation : undefined),
  listTrackingKeys: ({ params }) => (params.site_id === siteId ? { data: trackingKeys } : undefined),
  // An invalid range answers 404 here, where the API answers 422; the mock does not tell them apart.
  getStatsAggregate: inEnvironment(({ query }) => {
    const range = resolveRange(query);
    const comparison = range && resolveComparison(range, query);
    if (!range || comparison === undefined) return undefined;
    const factor = filterShare(query);
    const result = scaleCounts(aggregate(range), factor);
    return comparison
      ? { ...result, comparison: { range: comparison, results: scaleCounts(aggregate(comparison), factor).results } }
      : result;
  }),
  getStatsTimeseries: inEnvironment(({ query }) => {
    const range = resolveRange(query);
    const comparison = range && resolveComparison(range, query);
    if (!range || comparison === undefined) return undefined;
    const interval = (query.get("interval") ?? "day") as Schemas["StatsTimeseries"]["interval"];
    const factor = filterShare(query);
    const result = scaleCounts(timeseries(range, interval), factor);
    return comparison
      ? { ...result, comparison: { range: comparison, points: scaleCounts(timeseries(comparison, interval), factor).points } }
      : result;
  }),
  getStatsBreakdown: inEnvironment(({ query }) => {
    const range = resolveRange(query);
    if (!range) return undefined;
    const dimension = query.get("dimension") as Schemas["Dimension"];
    // The rows are for the last 30 days; other ranges get them scaled by their visitors.
    const scale = (aggregate(range).results.visitors!.value / thirtyDayVisitors) * filterShare(query, dimension);
    const own = query.getAll("filter").map(readFilter).filter((filter) => filter?.dimension === dimension);
    const rows = (breakdownRows[dimension] ?? [])
      .filter((r) => own.every((filter) => matches(filter!, r.value)))
      .map((r) => row(r.value, Math.round(r.visitors * scale), Math.round(r.pageviews * scale)))
      // Visits by their first event's value (count=visits): about 1.1 visits per visitor in the mock.
      .map((r) => (query.get("count") === "visits" ? { ...r, visits: Math.round(r.visitors * 1.1) } : r));
    return { site_id: siteId, environment: "production", range, dimension, rows, next_cursor: null };
  }),
  getStatsEvents: inEnvironment(({ params, query }) => {
    const range = resolveRange(query);
    return params.site_id === siteId && range ? scaleCounts(events(range), filterShare(query)) : undefined;
  }),
  getStatsPages: inEnvironment(({ params, query }) => {
    const range = resolveRange(query);
    const sort = (query.get("sort") ?? "entries") as Schemas["PageSort"];
    return params.site_id === siteId && range ? scaleCounts(pages(range, sort), filterShare(query)) : undefined;
  }),
  // The contract's example goals (GoalList) with their example conversions, for the requested range.
  getStatsConversions: inEnvironment(({ params, query }) => {
    const range = resolveRange(query);
    const example = Object.values(operationExamples.getStatsConversions.examples)[0] as Schemas["StatsConversions"];
    return params.site_id === siteId && range ? { ...example, range } : undefined;
  }),
  // The contract's example revenue (euros and US dollars), its days repeated over the requested range.
  getStatsRevenue: inEnvironment(({ params, query }) => {
    const range = resolveRange(query);
    const example = Object.values(operationExamples.getStatsRevenue.examples)[0] as Schemas["StatsRevenue"];
    if (params.site_id !== siteId || !range) return undefined;
    const days = Array.from({ length: range.days }, (_, i) => ({ ...example.days[i % example.days.length], date: addDays(range.from, i) }));
    return { ...example, range, rates: { source: "ecb", first_date: range.from, last_date: range.to }, days };
  }),
  // The contract's example funnel (FunnelList) with its example steps, for the requested range.
  getStatsFunnel: inEnvironment(({ params, query }) => {
    const range = resolveRange(query);
    const example = Object.values(operationExamples.getStatsFunnel.examples)[0] as Schemas["StatsFunnel"];
    return params.site_id === siteId && params.funnel_id === example.funnel_id && range ? { ...example, range } : undefined;
  }),
  getStatsRealtime: inEnvironment(
    ({ params }): Schemas["StatsRealtime"] | undefined =>
      params.site_id === siteId ? { visitors_now: 23, window_minutes: 5, as_of: "2026-12-31T21:58:00Z" } : undefined,
  ),
  getUsage: ({ query }) => usage({ from: query.get("from") ?? undefined, to: query.get("to") ?? undefined }),
  getQuota: () => ({
    organization_id: organizationId,
    period_starts_on: "2026-12-01",
    period_ends_on: "2026-12-31",
    production: { state: "normal", events: 600_000, allowance: null, grace_ends_at: null, refused_until: null },
    non_production: { state: "normal", events: 40_000, allowance: null, grace_ends_at: null, refused_until: null },
  }),
  // Early access: this prototype bills nobody, like a server without Stripe.
  getBilling: () => ({
    organization_id: organizationId,
    enabled: false,
    plan: {
      id: "early_access",
      name: "Early access",
      entitlements: {
        events: { included: true, limit: null },
        non_production_events: { included: true, limit: null },
        team_members: { included: true, limit: 500 },
        api_keys: { included: true, limit: 50 },
        shared_links: { included: true, limit: 50 },
        require_mfa: { included: true, limit: null },
      },
    },
    status: "none",
    trial_ends_at: null,
    current_period_ends_at: null,
    cancel_at_period_end: false,
    trial_available: false,
    can_manage: false,
    plans: [],
  }),
  listEvents: listExplorerEvents(siteId, site.environments),
  listDiagnostics: listDiagnostics(siteId, site.environments),
  ...schemaSeeds(siteId),
};
