import type { Schemas } from "@openmetrics/api-client";
import { describe, expect, it } from "vitest";
import {
  comparedWith,
  toBreakdownShares,
  toConversionsMetric,
  percentChange,
  pointsChange,
  placeName,
  toCountryShares,
  toAccountProfile,
  toLegal,
  toCurrentUser,
  toDeviceShares,
  toEventCounts,
  toEventPoints,
  toPageShares,
  toPageStats,
  toPlaceShares,
  toStatMetrics,
  toTrafficPoints,
  toUsageSummary,
  toSiteOption,
  toValueShares,
  toWebsite,
} from "@/lib/data/mappers";

const siteId = "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01";
const range: Schemas["ResolvedRange"] = { preset: "7d", from: "2026-12-07", to: "2026-12-13", timezone: "UTC", days: 7 };

const aggregate = (visitors: number, pageviews: number, bounceRate: number | null = 0.4): Schemas["StatsAggregate"] => ({
  site_id: siteId,
  environment: "production",
  range,
  results: {
    visitors: { value: visitors },
    average_daily_visitors: { value: visitors / 7 },
    pageviews: { value: pageviews },
    custom_events: { value: 0 },
    visits: { value: visitors * 2 },
    bounce_rate: { value: bounceRate },
    visit_duration: { value: 60 },
    views_per_visit: { value: 1.5 },
  },
});

const breakdown = (dimension: Schemas["Dimension"], rows: [string | null, number, number][]): Schemas["StatsBreakdown"] => ({
  site_id: siteId,
  environment: "production",
  range,
  dimension,
  rows: rows.map(([value, visitors, pageviews]) => ({ value, visitors, pageviews })),
  next_cursor: null,
});

const series: Schemas["StatsTimeseries"] = {
  site_id: siteId,
  environment: "production",
  range,
  interval: "day",
  points: [
    { start: "2026-12-12T00:00:00+01:00", visitors: 10, pageviews: 30, custom_events: 2, visits: 12, bounce_rate: 0.417 },
    { start: "2026-12-13T00:00:00+01:00", visitors: 20, pageviews: 50, visits: 0 },
  ],
};

describe("toCurrentUser", () => {
  const user: Schemas["User"] = {
    id: "u",
    email: "ada@example.com",
    display_name: "Ada Lovelace",
    locale: "en",
    account_management_url: "https://idp.example/account",
    terms: null,
    created_at: "2026-12-13T09:00:00Z",
  };

  it("uses the first name for greetings", () => {
    expect(toCurrentUser(user)).toEqual({ name: "Ada", fullName: "Ada Lovelace", email: "ada@example.com", initial: "A" });
  });

  it("falls back to the email address without a display name", () => {
    expect(toCurrentUser({ ...user, display_name: null })).toMatchObject({ name: "ada", fullName: "ada", initial: "A" });
  });
});

describe("toLegal", () => {
  const user: Schemas["User"] = {
    id: "u",
    email: "ada@example.com",
    display_name: "Ada Lovelace",
    locale: "en",
    account_management_url: "https://idp.example/account",
    terms: { version: "2027-01-15", accepted_at: null },
    created_at: "2026-12-13T09:00:00Z",
  };

  it("gives the terms to accept and the website's legal pages", () => {
    expect(toLegal(user, "https://www.example.com")).toEqual({
      terms: { version: "2027-01-15", acceptedAt: null },
      links: {
        terms: "https://www.example.com/terms",
        privacy: "https://www.example.com/privacy",
        dpa: "https://www.example.com/dpa",
        subprocessors: "https://www.example.com/subprocessors",
      },
    });
  });

  it("has no terms when the service requires none", () => {
    expect(toLegal({ ...user, terms: null }, "https://www.example.com").terms).toBeNull();
  });
});

describe("toAccountProfile", () => {
  it("adds the identity provider's account page to the user", () => {
    const user: Schemas["User"] = {
      id: "u",
      email: "ada@example.com",
      display_name: "Ada Lovelace",
      locale: "en",
      account_management_url: "https://idp.example/account",
      terms: null,
      created_at: "2026-12-13T09:00:00Z",
    };
    expect(toAccountProfile(user)).toEqual({
      name: "Ada",
      fullName: "Ada Lovelace",
      email: "ada@example.com",
      initial: "A",
      accountManagementUrl: "https://idp.example/account",
    });
  });
});

describe("percentChange", () => {
  it("rounds to one decimal, and is null without a previous value or from 0", () => {
    expect(percentChange(48_750, 43_333)).toBe(12.5);
    expect(percentChange(90, 100)).toBe(-10);
    expect(percentChange(0, 0)).toBe(0);
    expect(percentChange(5, 0)).toBeNull();
    expect(percentChange(5, undefined)).toBeNull();
  });
});

/** An aggregate with the comparison's results of `previous`. */
const compared = (current: Schemas["StatsAggregate"], previous: Schemas["StatsAggregate"]): Schemas["StatsAggregate"] => ({
  ...current,
  comparison: { range: { ...range, preset: "custom", from: "2026-11-30", to: "2026-12-06" }, results: previous.results },
});

describe("toStatMetrics", () => {
  it("builds the eight cards in order with change and daily trend", () => {
    const cards = toStatMetrics(compared(aggregate(210, 400, 0.42), aggregate(200, 500, 0.4)), series, "the previous period");

    expect(cards.map((c) => c.id)).toEqual([
      "visitors",
      "visits",
      "pageviews",
      "bounceRate",
      "visitDuration",
      "viewsPerVisit",
      "avgDailyVisitors",
      "customEvents",
    ]);
    expect(cards[0]).toMatchObject({
      value: 210,
      change: 5,
      comparedWith: "the previous period",
      labelKey: "stats.visitors",
      trend: [10, 20],
      format: "number",
    });
    expect(cards[1]).toMatchObject({ value: 420, change: 5, trend: [12, 0] });
    expect(cards[2]).toMatchObject({ value: 400, change: -20, trend: [30, 50] });
    // Bounce rate as a percentage, its change in percentage points (40 % to 42 %); a rise is bad news; a day without
    // visits is 0 in the sparkline.
    expect(cards[3]).toMatchObject({
      value: 42,
      change: 2,
      changeUnit: "points",
      format: "percent",
      lowerIsBetter: true,
      trend: [41.7, 0],
    });
    // Visit duration in seconds and views per visit, without a sparkline: the timeseries has neither.
    expect(cards[4]).toMatchObject({ value: 60, change: 0, format: "duration", lowerIsBetter: false, trend: [] });
    expect(cards[5]).toMatchObject({ value: 1.5, change: 0, format: "number", trend: [] });
    expect(cards[6]).toMatchObject({ value: 30, trend: [10, 20] });
    expect(cards[7]).toMatchObject({ value: 0, change: 0, trend: [2, 0] });
  });

  it("shows no visit duration or views per visit without visits, and no change for them", () => {
    const none = aggregate(0, 0, null);
    none.results.visit_duration = { value: null };
    none.results.views_per_visit = { value: null };

    const cards = toStatMetrics(compared(none, aggregate(1, 1)), series);

    expect(cards.filter((c) => c.id === "visitDuration" || c.id === "viewsPerVisit")).toMatchObject([
      { value: null, change: null },
      { value: null, change: null },
    ]);
  });

  it("shows no bounce rate without visits", () => {
    expect(toStatMetrics(compared(aggregate(0, 0, null), aggregate(1, 1)), series)[3]).toMatchObject({ value: null, change: 0 });
  });

  it("shows no change without a comparison", () => {
    expect(toStatMetrics(aggregate(1, 1), series, "the previous period").every((c) => c.change === null && c.comparedWith === null)).toBe(
      true,
    );
  });
});

describe("comparedWith", () => {
  it("names the comparison, with the dates of a custom one", () => {
    const resolved = { from: "2026-11-01", to: "2026-11-30" };
    expect(comparedWith("previous_period", resolved)).toBe("the previous period");
    expect(comparedWith("previous_year", resolved)).toBe("the same dates a year earlier");
    expect(comparedWith("custom", resolved)).toBe("Nov 1 – Nov 30");
    expect(comparedWith(undefined, resolved)).toBeNull();
    expect(comparedWith("previous_period", undefined)).toBeNull();
  });
});

describe("toConversionsMetric", () => {
  const range = { preset: "30d", from: "2026-12-02", to: "2026-12-31", timezone: "UTC", days: 30 } as Schemas["StatsConversions"]["range"];
  const site = { site_id: "site-1", environment: "production", reporting_currency: "EUR" as const };
  const goal = (goal_id: string, conversions: number) => ({ goal_id, conversions, total: 10, conversion_rate: conversions / 10, revenue: null });

  it("sums the goals' conversions and compares the sum with the comparison range", () => {
    const conversions = {
      ...site,
      range,
      goals: [goal("g-1", 6), goal("g-2", 3)],
      comparison: { range, goals: [goal("g-1", 4), goal("g-2", 2)] },
    } as Schemas["StatsConversions"];

    const metric = toConversionsMetric(conversions, "the previous period");

    expect(metric).toMatchObject({ value: 9, change: 50, comparedWith: "the previous period" });
  });

  it("has no change without a comparison, and no card without goals", () => {
    const conversions = { ...site, range, goals: [goal("g-1", 6)] } as Schemas["StatsConversions"];

    expect(toConversionsMetric(conversions, "the previous period")).toMatchObject({ value: 6, change: null, comparedWith: null });
    expect(toConversionsMetric({ ...site, range, goals: [] } as Schemas["StatsConversions"])).toBeNull();
  });
});

describe("toTrafficPoints", () => {
  it("uses the local date of each point", () => {
    expect(toTrafficPoints(series)).toEqual([
      { date: "2026-12-12", visitors: 10, pageviews: 30 },
      { date: "2026-12-13", visitors: 20, pageviews: 50 },
    ]);
  });

  it("adds the comparison's point at the same position, while it has one", () => {
    const withComparison: Schemas["StatsTimeseries"] = {
      ...series,
      comparison: {
        range: { ...range, preset: "custom", from: "2025-12-12", to: "2025-12-12", days: 1 },
        points: [{ start: "2025-12-12T00:00:00Z", visitors: 7, pageviews: 9 }],
      },
    };

    expect(toTrafficPoints(withComparison)).toEqual([
      { date: "2026-12-12", visitors: 10, pageviews: 30, previous: { date: "2025-12-12", visitors: 7, pageviews: 9 } },
      { date: "2026-12-13", visitors: 20, pageviews: 50 },
    ]);
  });

  it("adds the local hour to hourly points", () => {
    const hourly: Schemas["StatsTimeseries"] = {
      ...series,
      interval: "hour",
      points: [
        { start: "2026-12-13T00:00:00+01:00", visitors: 1, pageviews: 2 },
        { start: "2026-12-13T23:00:00+01:00", visitors: 3, pageviews: 4 },
      ],
    };

    expect(toTrafficPoints(hourly)).toEqual([
      { date: "2026-12-13", time: "00:00", visitors: 1, pageviews: 2 },
      { date: "2026-12-13", time: "23:00", visitors: 3, pageviews: 4 },
    ]);
  });
});

describe("toCountryShares", () => {
  it("lists the top countries by visitors and puts the rest and unknown locations in Others", () => {
    const rows = breakdown("country", [
      ["US", 500, 0],
      [null, 100, 0],
      ["DE", 200, 0],
      ["GB", 100, 0],
      ["KE", 100, 0],
    ]);

    expect(toCountryShares(rows, 2)).toEqual([
      { code: "US", isoNumeric: "840", name: "United States", share: 50 },
      { code: "DE", isoNumeric: "276", name: "Germany", share: 20 },
      { code: null, isoNumeric: null, name: "Others", share: 30 },
    ]);
  });

  it("is empty without data", () => {
    expect(toCountryShares(breakdown("country", []))).toEqual([]);
  });
});

describe("toPageShares and toDeviceShares", () => {
  it("compute shares of pageviews for pages", () => {
    expect(toPageShares(breakdown("page", [["/", 0, 75], ["/docs", 0, 25]]))).toEqual([
      { path: "/", share: 75 },
      { path: "/docs", share: 25 },
    ]);
  });

  it("compute shares of visitors for known device types only", () => {
    expect(toDeviceShares(breakdown("device", [["desktop", 60, 0], [null, 50, 0], ["mobile", 40, 0]]))).toEqual([
      { key: "desktop", labelKey: "devices.desktop", share: 60 },
      { key: "mobile", labelKey: "devices.mobile", share: 40 },
    ]);
  });
});

describe("toPageStats", () => {
  it("gives the pages with bounce rates in percent, and null where there is no basis", () => {
    const pages: Schemas["StatsPages"] = {
      site_id: siteId,
      environment: "production",
      range,
      sort: "entries",
      rows: [
        { page: "/", entries: 8, bounce_rate: 0.375, exits: 5, pageviews: 12, time_on_page: 47, scroll_depth: 58 },
        { page: "/docs", entries: 0, bounce_rate: null, exits: 3, pageviews: 3, time_on_page: null, scroll_depth: null },
      ],
      next_cursor: null,
    };

    expect(toPageStats(pages)).toEqual([
      { page: "/", entries: 8, bounceRate: 37.5, exits: 5, pageviews: 12, timeOnPage: 47, scrollDepth: 58 },
      { page: "/docs", entries: 0, bounceRate: null, exits: 3, pageviews: 3, timeOnPage: null, scrollDepth: null },
    ]);
  });
});

describe("toBreakdownShares", () => {
  it("lists the top values by visitors, none included, with their counts and share of all rows", () => {
    const rows = breakdown("source", [["google.com", 60, 90], [null, 30, 31], ["github.com", 10, 12]]);

    expect(toBreakdownShares(rows, 2)).toEqual([
      { value: "google.com", visitors: 60, pageviews: 90, share: 60 },
      { value: null, visitors: 30, pageviews: 31, share: 30 },
    ]);
  });

  it("is empty without data", () => {
    expect(toBreakdownShares(breakdown("campaign", []))).toEqual([]);
  });
});

describe("placeName", () => {
  it.each([
    ["DE", "Germany"],
    ["Bavaria, DE", "Bavaria, Germany"],
    ["Munich, Bavaria, DE", "Munich, Bavaria, Germany"],
    ["Tokyo, JP", "Tokyo, Japan"],
    ["Georgia, US", "Georgia, United States"],
  ])("spells out the country of %s", (value, name) => {
    expect(placeName(value)).toBe(name);
  });

  it.each(["Munich", "Bavaria, de", "Munich, DEU", ""])("leaves %j as it is without a country code at the end", (value) => {
    expect(placeName(value)).toBe(value);
  });
});

describe("toPlaceShares", () => {
  it("lists the top locations with their countries spelled out, unknown included", () => {
    const rows = breakdown("city", [["London, England, GB", 60, 90], [null, 30, 31], ["Tokyo, JP", 10, 12]]);

    expect(toPlaceShares(rows)).toEqual([
      { value: "London, England, GB", label: "London, England, United Kingdom", visitors: 60, pageviews: 90, share: 60 },
      { value: null, visitors: 30, pageviews: 31, share: 30 },
      { value: "Tokyo, JP", label: "Tokyo, Japan", visitors: 10, pageviews: 12, share: 10 },
    ]);
  });
});

describe("toValueShares", () => {
  it("lists the top values by visitors, unknown included, with their share of all rows", () => {
    const rows = breakdown("browser", [["Chrome", 50, 0], [null, 30, 0], ["Firefox", 15, 0], ["Edge", 5, 0]]);

    expect(toValueShares(rows, 3)).toEqual([
      { value: "Chrome", share: 50 },
      { value: null, share: 30 },
      { value: "Firefox", share: 15 },
    ]);
  });

  it("is empty without data", () => {
    expect(toValueShares(breakdown("os", []))).toEqual([]);
  });
});

describe("toEventCounts and toEventPoints", () => {
  const events = (rows: [string, number, number][]): Schemas["StatsEvents"] => ({
    site_id: siteId,
    environment: "production",
    range,
    rows: rows.map(([name, custom_events, visitors]) => ({ name, custom_events, visitors })),
    next_cursor: null,
  });

  it("keep each name's counts and add its share of the custom events", () => {
    expect(toEventCounts(events([["signup", 3, 2], ["download", 1, 1]]))).toEqual([
      { name: "signup", customEvents: 3, visitors: 2, share: 75 },
      { name: "download", customEvents: 1, visitors: 1, share: 25 },
    ]);
    expect(toEventCounts(events([["signup", 0, 0]]))[0].share).toBe(0);
  });

  it("count custom events per local date, or per local date and hour", () => {
    expect(toEventPoints(series)).toEqual([
      { date: "2026-12-12", customEvents: 2 },
      { date: "2026-12-13", customEvents: 0 },
    ]);
    const hourly = { ...series, interval: "hour" as const, points: [{ start: "2026-12-13T09:00:00+01:00", custom_events: 4 }] };
    expect(toEventPoints(hourly)).toEqual([{ date: "2026-12-13T09:00", customEvents: 4 }]);
  });

  it("add the comparison's custom events at the same position, where the comparison has a point", () => {
    const compared = {
      ...series,
      comparison: { range, points: [{ start: "2026-12-05T00:00:00+01:00", custom_events: 5 }] },
    } as Schemas["StatsTimeseries"];

    expect(toEventPoints(compared)).toEqual([
      { date: "2026-12-12", customEvents: 2, previousCustomEvents: 5 },
      { date: "2026-12-13", customEvents: 0 },
    ]);
  });
});

const usage: Schemas["Usage"] = {
  organization_id: "o",
  from: "2026-11-01",
  to: "2026-12-13",
  ledger_complete_through: "2026-12-12",
  totals: { billable_events: 60, duplicate_events: 0, rejected_events: 0 },
  days: [
    { date: "2026-11-30", billable_events: 10, duplicate_events: 0, rejected_events: 0 },
    { date: "2026-12-01", billable_events: 20, duplicate_events: 0, rejected_events: 0 },
    { date: "2026-12-12", billable_events: 30, duplicate_events: 0, rejected_events: 0 },
  ],
  sites: [{ site_id: siteId, site_name: "Shop", billable_events: 60, duplicate_events: 0, rejected_events: 0 }],
  current_period: {
    starts_on: "2026-12-01",
    ends_on: "2026-12-31",
    complete_through: "2026-12-12",
    plan: { id: "team", name: "Team" },
    production_events: 45,
    non_production_events: 5,
    production_allowance: 1000,
    non_production_allowance: null,
    production_forecast: 116,
  },
};

describe("toUsageSummary", () => {
  it("sums days per month and reports the month of the range end as used", () => {
    expect(toUsageSummary(usage)).toEqual({
      eventsUsed: 50,
      countedThrough: "2026-12-12",
      history: [
        { month: "2026-11-01", events: 10 },
        { month: "2026-12-01", events: 50 },
      ],
      period: {
        startsOn: "2026-12-01",
        endsOn: "2026-12-31",
        planName: "Team",
        productionEvents: 45,
        nonProductionEvents: 5,
        productionAllowance: 1000,
        nonProductionAllowance: null,
        productionForecast: 116,
      },
    });
  });
});

describe("toWebsite", () => {
  const site: Schemas["Site"] = {
    id: siteId,
    organization_id: "o",
    name: "Shop",
    timezone: "UTC",
    reporting_currency: "EUR",
    personal_data_guard: "warn",
    retention_months: 24,
    hostnames: ["shop.example.com"],
    environments: ["production"],
    created_at: "2026-12-10T09:00:00Z",
    updated_at: "2026-12-10T09:00:00Z",
  };
  const installation = (status: Schemas["Installation"]["status"]): Schemas["Installation"] => ({
    status,
    first_event_at: null,
    last_event_at: null,
    events_last_24_hours: 0,
    checked_at: "2026-12-13T09:00:00Z",
  });

  it("shows the first hostname, the name and whether events arrive", () => {
    expect(toWebsite(site, installation("receiving"), usage)).toEqual({
      id: siteId,
      label: "shop.example.com",
      environments: ["production"],
      name: "Shop",
      addedOn: "2026-12-10",
      installation: "receiving",
      eventsThisMonth: 60,
    });
    expect(toWebsite(site, installation("waiting_for_events"), usage)).toMatchObject({ installation: "waiting_for_events" });
  });

  it("counts no events for a site the ledger does not list, and none known without usage", () => {
    expect(toWebsite({ ...site, id: "other" }, undefined, usage)).toMatchObject({ installation: "unknown", eventsThisMonth: 0 });
    expect(toWebsite(site, installation("receiving"), undefined)).toMatchObject({ eventsThisMonth: null });
  });

  it("labels a site without hostnames with its name", () => {
    expect(toSiteOption({ ...site, hostnames: [] })).toEqual({ id: siteId, label: "Shop", environments: ["production"] });
  });
});

describe("pointsChange", () => {
  it("gives a rate's change as the difference in percentage points", () => {
    expect(pointsChange(42, 40)).toBe(2);
    expect(pointsChange(37.55, 40)).toBe(-2.5);
    expect(pointsChange(40, undefined)).toBeNull();
    expect(pointsChange(12, 0)).toBe(12);
  });
});
