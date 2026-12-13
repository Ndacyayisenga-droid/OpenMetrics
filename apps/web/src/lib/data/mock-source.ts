import type { Schemas } from "@openmetrics/api-client";
import { pageviewSeries, visitorSeries } from "@/lib/dashboard-data";
import type { DataSource } from "@/lib/data/source";

/**
 * In-memory data in the shapes of contracts/openapi.yaml, so pages render without a backend.
 * It returns fixed data for December 2026 and ignores most parameters; a `custom` range on the
 * aggregate is treated as the previous period, for the cards' change values.
 *
 * TODO(P0-18, #18): replace with MSW handlers and fixtures generated from the contract.
 */

const organizationId = "0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80";
const siteId = "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01";
const timezone = "Europe/Berlin";

export const mockUser: Schemas["User"] = {
  id: "0193b9e8-3c2a-7b10-8a21-9f0e1d2c3b4a",
  email: "noah@example.com",
  display_name: "Noah Tayebwa",
  locale: "en",
  account_management_url: "https://auth.open-metrics.com/ui/console/users/me",
  created_at: "2026-12-10T08:55:00Z",
};

const organization: Schemas["Organization"] = {
  id: organizationId,
  name: "Open Metrics",
  role: "owner",
  created_at: "2026-12-10T08:55:00Z",
};

const site: Schemas["Site"] = {
  id: siteId,
  organization_id: organizationId,
  name: "Open Metrics",
  timezone,
  hostnames: ["open-metrics.com"],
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

// "Last 30 days" ending 31 December: 2 to 31 December.
const days = 30;
const dailyVisitors = visitorSeries.slice(-days);
const dailyPageviews = pageviewSeries.slice(-days);
const range = (from: string, to: string, preset: Schemas["RangePreset"]): Schemas["ResolvedRange"] => ({
  preset,
  from,
  to,
  timezone,
  days,
});
const currentRange = range("2026-12-02", "2026-12-31", "30d");
const previousRange = range("2026-11-02", "2026-12-01", "custom");

const aggregate = (
  r: Schemas["ResolvedRange"],
  visitors: number,
  averageDailyVisitors: number,
  pageviews: number,
  customEvents: number,
): Schemas["StatsAggregate"] => ({
  site_id: siteId,
  environment: "production",
  range: r,
  results: {
    visitors: { value: visitors },
    average_daily_visitors: { value: averageDailyVisitors },
    pageviews: { value: pageviews },
    custom_events: { value: customEvents },
  },
});

const currentAggregate = aggregate(currentRange, 48_750, 1625, 142_320, 4892);
const previousAggregate = aggregate(previousRange, 43_333, 1421.7, 121_849, 4073);

const timeseries: Schemas["StatsTimeseries"] = {
  site_id: siteId,
  environment: "production",
  range: currentRange,
  interval: "day",
  points: dailyVisitors.map((visitors, i) => ({
    start: `2026-12-${String(i + 2).padStart(2, "0")}T00:00:00+01:00`,
    visitors,
    pageviews: dailyPageviews[i],
    custom_events: Math.round(dailyPageviews[i] * 0.034),
  })),
};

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
  device: [row("desktop", 6230, 11300), row("mobile", 3410, 6200), row("tablet", 360, 650)],
  referrer: [],
  source: [],
  browser: [],
  os: [],
};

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
  };
}

export const mockSource: DataSource = {
  getMe: async () => mockUser,
  listOrganizations: async () => [organization],
  listSites: async (id) => (id === organizationId ? [site] : []),
  getInstallation: async () => installation,
  getAggregate: async (_siteId, query) => (query.range === "custom" ? previousAggregate : currentAggregate),
  getTimeseries: async () => timeseries,
  getBreakdown: async (_siteId, query) => ({
    site_id: siteId,
    environment: "production",
    range: currentRange,
    dimension: query.dimension,
    rows: breakdownRows[query.dimension],
    next_cursor: null,
  }),
  getUsage: async (_organizationId, query) => usage(query),
};
