import { http, HttpResponse } from "msw";
import { describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import { getCurrentUser } from "@/lib/data/me";
import { getCurrentSite, getSiteSettings, getWebsites } from "@/lib/data/sites";
import {
  emptyAcquisition,
  emptyDashboard,
  emptyEngagement,
  emptyEvents,
  emptyLocations,
  emptyOverview,
  getAcquisitionData,
  getAcquisitionForRange,
  getDashboardData,
  getDashboardForRange,
  getEngagementData,
  getEngagementForRange,
  getEventsData,
  getEventsForRange,
  getLocationData,
  getLocationsForRange,
  getOverviewData,
  getOverviewForRange,
  getVisitorsNow,
} from "@/lib/data/stats";
import { getUsageSummary } from "@/lib/data/usage";

const siteId = "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01";
const site = { id: siteId, timezone: "Europe/Berlin" };

// The mock's today is 31 December 2026 in Europe/Berlin; its daily visitors are visitorSeries in src/mocks/seeds.ts.
describe("the dashboard for the URL's range", () => {
  it("shows today by the hour, compared with yesterday", async () => {
    const data = await getDashboardData(siteId, { range: "today" });

    expect(data.range).toEqual({ from: "2026-12-31", to: "2026-12-31", timezone: "Europe/Berlin" });
    expect(data.stats[0]).toMatchObject({ id: "visitors", value: 27_500, change: -15.6 });
    expect(data.traffic).toHaveLength(24);
    expect(data.traffic.map((p) => p.time)).toEqual(
      Array.from({ length: 24 }, (_, hour) => `${String(hour).padStart(2, "0")}:00`),
    );
    expect(data.traffic.every((p) => p.date === "2026-12-31")).toBe(true);
  });

  it("shows a custom range by day, compared with the days just before it", async () => {
    const data = await getDashboardData(siteId, { range: "custom", from: "2026-12-01", to: "2026-12-07" });

    expect(data.range).toEqual({ from: "2026-12-01", to: "2026-12-07", timezone: "Europe/Berlin" });
    expect(data.stats.filter((s) => s.id === "visitors" || s.id === "avgDailyVisitors").map((s) => [s.id, s.value, s.change])).toEqual([
      ["visitors", 49_100, -70.8],
      ["avgDailyVisitors", 7014.3, -70.8],
    ]);
    expect(data.traffic.map((p) => p.date)).toEqual([
      "2026-12-01",
      "2026-12-02",
      "2026-12-03",
      "2026-12-04",
      "2026-12-05",
      "2026-12-06",
      "2026-12-07",
    ]);
    expect(data.traffic[0]).toEqual({
      date: "2026-12-01",
      visitors: 5200,
      pageviews: 9400,
      previous: { date: "2026-11-24", visitors: 20_060, pageviews: 25_670 },
    });
  });

  it("is empty without a site", async () => {
    expect(await getOverviewForRange(undefined, { range: "30d" })).toEqual(emptyOverview);
    expect(await getDashboardForRange(undefined, { range: "30d" })).toEqual(emptyDashboard);
    expect(await getEventsForRange(undefined, { range: "30d" })).toEqual(emptyEvents);
    expect(await getAcquisitionForRange(undefined, { range: "30d" })).toEqual(emptyAcquisition);
    expect(await getEngagementForRange(undefined, { range: "30d" })).toEqual(emptyEngagement);
    expect(await getLocationsForRange(undefined, { range: "30d" })).toEqual(emptyLocations);
  });

  it("is null for a range the stats API refuses", async () => {
    server.use(
      http.get("*/api/v1/sites/:site_id/stats/*", () =>
        HttpResponse.json(
          {
            type: "https://docs.open-metrics.com/problems/validation_failed",
            title: "Request is not valid",
            status: 422,
            code: "validation_failed",
            errors: [{ pointer: "#/query/to", code: "out_of_range", detail: "to cannot be after today (2026-12-31)." }],
          },
          { status: 422, headers: { "Content-Type": "application/problem+json" } },
        ),
      ),
    );

    expect(await getOverviewForRange(site, { range: "custom", from: "2026-12-01", to: "2027-01-01" })).toBeNull();
    expect(await getDashboardForRange(site, { range: "custom", from: "2026-12-01", to: "2027-01-01" })).toBeNull();
    expect(await getEventsForRange(site, { range: "custom", from: "2026-12-01", to: "2027-01-01" })).toBeNull();
    expect(await getAcquisitionForRange(site, { range: "custom", from: "2026-12-01", to: "2027-01-01" })).toBeNull();
    expect(await getEngagementForRange(site, { range: "custom", from: "2026-12-01", to: "2027-01-01" })).toBeNull();
    expect(await getLocationsForRange(site, { range: "custom", from: "2026-12-01", to: "2027-01-01" })).toBeNull();
  });

  it("still fails for other errors", async () => {
    server.use(
      http.get("*/api/v1/sites/:site_id/stats/*", () =>
        HttpResponse.json(
          { type: "https://docs.open-metrics.com/problems/not_found", title: "Resource not found", status: 404, code: "not_found" },
          { status: 404, headers: { "Content-Type": "application/problem+json" } },
        ),
      ),
    );

    await expect(getOverviewForRange(site, { range: "30d" })).rejects.toMatchObject({ code: "not_found" });
    await expect(getDashboardForRange(site, { range: "30d" })).rejects.toMatchObject({ code: "not_found" });
    await expect(getEventsForRange(site, { range: "30d" })).rejects.toMatchObject({ code: "not_found" });
    await expect(getAcquisitionForRange(site, { range: "30d" })).rejects.toMatchObject({ code: "not_found" });
    await expect(getEngagementForRange(site, { range: "30d" })).rejects.toMatchObject({ code: "not_found" });
    await expect(getLocationsForRange(site, { range: "30d" })).rejects.toMatchObject({ code: "not_found" });
  });
});

describe("the comparison of the dashboard, the Events page and Reports → Engagement", () => {
  /** Records the compare parameters of each aggregate and timeseries request. */
  function recordCompare() {
    const asked: string[] = [];
    server.use(
      http.get("*/api/v1/sites/:site_id/stats/:kind", ({ request, params }) => {
        if (params.kind !== "aggregate" && params.kind !== "timeseries") return;
        const query = new URL(request.url).searchParams;
        asked.push(`${String(params.kind)} ${query.get("compare")} ${query.get("compare_from")} ${query.get("compare_to")}`);
        // Nothing returned: the mock's own handler answers.
      }),
    );
    return asked;
  }

  it("is the previous period by default, in one request with the range's own stats", async () => {
    const asked = recordCompare();

    const data = await getDashboardData(siteId, { range: "7d" });

    expect(asked.sort()).toEqual(["aggregate previous_period null null", "timeseries previous_period null null"]);
    expect(data.comparison).toEqual({ from: "2026-12-18", to: "2026-12-24", timezone: "Europe/Berlin" });
    expect(data.stats[0]).toMatchObject({ id: "visitors", comparedWith: "the previous period" });
    expect(data.stats[0]!.change).not.toBeNull();
    expect(data.traffic[0]!.previous).toMatchObject({ date: "2026-12-18" });
  });

  it("passes a custom comparison and names its dates", async () => {
    const asked = recordCompare();

    const data = await getDashboardData(siteId, { range: "7d" }, { compare: "custom", compare_from: "2026-12-01", compare_to: "2026-12-07" });

    expect(asked).toContain("aggregate custom 2026-12-01 2026-12-07");
    expect(data.comparison).toMatchObject({ from: "2026-12-01", to: "2026-12-07" });
    expect(data.stats[0]!.comparedWith).toMatch(/^Dec 1 – Dec 7/);
  });

  it("is a year earlier on request", async () => {
    const data = await getEventsData(siteId, { range: "7d" }, { compare: "previous_year" });

    expect(data.comparedWith).toBe("the same dates a year earlier");
    expect(data.change).not.toBeNull();
    expect(data.trend.every((point) => point.previousCustomEvents !== undefined)).toBe(true);
  });

  it("leaves out every change without a comparison", async () => {
    const asked = recordCompare();

    const [dashboard, events, engagement] = await Promise.all([
      getDashboardData(siteId, { range: "7d" }, {}),
      getEventsData(siteId, { range: "7d" }, {}),
      getEngagementData(siteId, { range: "7d" }, {}),
    ]);

    expect(asked.every((entry) => entry.endsWith("null null null"))).toBe(true);
    expect(dashboard.comparison).toBeNull();
    expect(dashboard.stats.every((stat) => stat.change === null && stat.comparedWith === null)).toBe(true);
    expect(dashboard.traffic.every((point) => point.previous === undefined)).toBe(true);
    expect([events.change, events.comparedWith]).toEqual([null, null]);
    expect(events.trend.every((point) => point.previousCustomEvents === undefined)).toBe(true);
    expect([engagement.visitDuration.change, engagement.bounceRate.change, engagement.viewsPerVisit.change]).toEqual([null, null, null]);
  });

  it("is passed on by the functions for the URL's range", async () => {
    const asked = recordCompare();

    await getDashboardForRange(site, { range: "7d" }, { compare: "previous_year" });
    await getEventsForRange(site, { range: "7d" }, { compare: "previous_year" });
    await getEngagementForRange(site, { range: "7d" }, { compare: "previous_year" });
    await getOverviewForRange(site, { range: "7d" }, { compare: "previous_year" });

    expect(asked.filter((entry) => entry.startsWith("aggregate"))).toEqual(Array(4).fill("aggregate previous_year null null"));
    expect(asked.filter((entry) => entry.startsWith("timeseries"))).toContain("timeseries previous_year null null");
  });
});

// The data functions against the mock API (src/mocks). The mock's stats add up its daily series
// (src/mocks/seeds.ts) for the requested range, so the cards, the trend and every range agree.
describe("Reports → Overview", () => {
  it("shows visitors, visits, pageviews and bounce rate with the dashboard's numbers and trend", async () => {
    const [overview, dashboard] = await Promise.all([
      getOverviewData(siteId, { range: "custom", from: "2026-12-01", to: "2026-12-07" }),
      getDashboardData(siteId, { range: "custom", from: "2026-12-01", to: "2026-12-07" }),
    ]);

    expect(overview.range).toEqual({ from: "2026-12-01", to: "2026-12-07", timezone: "Europe/Berlin" });
    expect(overview.stats.map((stat) => stat.id)).toEqual(["visitors", "visits", "pageviews", "bounceRate"]);
    expect(overview.stats).toEqual(overview.stats.map((stat) => dashboard.stats.find((other) => other.id === stat.id)));
    expect(overview.stats[0]).toMatchObject({ value: 49_100, change: -70.8 });
    expect(overview.traffic).toEqual(dashboard.traffic);
  });

  it("shows a single day by the hour", async () => {
    const overview = await getOverviewData(siteId, { range: "today" });

    expect(overview.traffic.map((point) => point.time)).toEqual(
      Array.from({ length: 24 }, (_, hour) => `${String(hour).padStart(2, "0")}:00`),
    );
  });
});

describe("data functions on the mock source", () => {
  it("load the dashboard of the current site", async () => {
    const site = await getCurrentSite();
    const data = await getDashboardData(site!.id);

    expect(data.stats.map((s) => [s.id, s.value, s.change])).toEqual([
      ["visitors", 484_084, 23.1],
      ["visits", 605_105, 23.1],
      ["pageviews", 679_100, 21.5],
      ["bounceRate", 41, 0],
      ["visitDuration", 154, 0],
      ["viewsPerVisit", 1.12, -1.8],
      ["avgDailyVisitors", 16_136.1, 23.1],
      // The conversions of the example goals (6,420 + 1,290) replace Custom events; they have no change.
      ["conversions", 7_710, null],
    ]);
    expect(data.countries.map((c) => [c.name, c.share])).toEqual([
      ["United States", 32.4],
      ["Germany", 18.7],
      ["United Kingdom", 12.1],
      ["Canada", 8.9],
      ["Others", 27.9],
    ]);
    expect(data.topPages.map((p) => [p.path, p.share])).toEqual([
      ["/", 34.2],
      ["/docs", 21.1],
      ["/pricing", 16.7],
      ["/blog", 14.6],
      ["/about", 13.4],
    ]);
    expect(data.devices.map((d) => [d.key, d.share])).toEqual([
      ["desktop", 62.3],
      ["mobile", 34.1],
      ["tablet", 3.6],
    ]);
    expect(data.browsers).toEqual([
      { value: "Chrome", share: 51.2 },
      { value: "Safari", share: 26.7 },
      { value: "Firefox", share: 12.4 },
      { value: "Edge", share: 7.1 },
      { value: null, share: 2.6 },
    ]);
    expect(data.operatingSystems.map((o) => [o.value, o.share])).toEqual([
      ["Windows", 37.9],
      ["macOS", 24.4],
      ["Android", 19.8],
      ["iOS", 15.6],
      ["Linux", 2.3],
    ]);
    expect(data.traffic).toHaveLength(30);
  });

  it("load Reports → Acquisition: the top values of each acquisition dimension", async () => {
    const data = await getAcquisitionData(siteId, { range: "7d" });

    expect(data.range).toEqual({ from: "2026-12-25", to: "2026-12-31", timezone: "Europe/Berlin" });
    expect(Object.keys(data.breakdowns)).toEqual(["channel", "source", "medium", "campaign", "term", "content"]);
    expect(data.breakdowns.channel.map((row) => [row.value, row.share])).toEqual([
      ["organic_search", 34.1],
      ["direct", 28.7],
      ["referral", 21],
      ["email", 9.2],
      ["social", 5.6],
      ["paid", 1.4],
    ]);
    expect(data.breakdowns.medium[0]).toMatchObject({ value: null, share: 89.4 });
    expect(data.breakdowns.campaign.map((row) => row.value)).toEqual([null, "december-launch", "weekly-digest", "brand-search"]);
  });

  it("load Reports → Acquisition over visits on request, asking each breakdown for them", async () => {
    const counts: (string | null)[] = [];
    server.use(
      http.get("*/api/v1/sites/:site_id/stats/breakdown", ({ request }) => {
        counts.push(new URL(request.url).searchParams.get("count"));
        // Nothing returned: the mock's own handler answers.
      }),
    );

    const pageviews = await getAcquisitionData(siteId, { range: "7d" });
    const visits = await getAcquisitionData(siteId, { range: "7d" }, "visits");

    // The default is left out, so a backend without `count` answers as before.
    expect(counts).toEqual([...Array(6).fill(null), ...Array(6).fill("visits")]);
    expect(pageviews.count).toBe("pageviews");
    expect(pageviews.breakdowns.channel[0]!.visits).toBeUndefined();
    expect(visits.count).toBe("visits");
    expect(visits.breakdowns.channel.every((row) => row.visits !== undefined)).toBe(true);
    expect(visits.breakdowns.channel.reduce((sum, row) => sum + row.share, 0)).toBeCloseTo(100, 0);
  });

  it("pass the filters to every stats request, the comparison's included", async () => {
    // GIVEN: the mock keeps the share of visitors a filter matches in its 30-day breakdown, here DE's 18.7%
    const all = await getDashboardData(siteId, { range: "7d" });

    // WHEN
    const germany = await getDashboardData(siteId, { range: "7d", filter: ["country:is:DE"] });

    // THEN
    const visitors = (data: typeof all) => data.stats.find((stat) => stat.id === "visitors")!;
    expect(visitors(germany).value).toBe(Math.round(visitors(all).value! * 0.187));
    // Filtered against the filtered comparison, the change stays about the same.
    expect(visitors(germany).change).toBeCloseTo(visitors(all).change!, 0);
    expect(germany.countries.map((country) => country.code)).toEqual(["DE"]);
    expect(germany.traffic.reduce((sum, point) => sum + point.visitors, 0)).toBeLessThan(
      all.traffic.reduce((sum, point) => sum + point.visitors, 0) / 4,
    );
  });

  it("load Reports → Locations: the top countries, regions and cities, with the countries spelled out", async () => {
    const data = await getLocationData(siteId, { range: "7d" });

    expect(data.range).toEqual({ from: "2026-12-25", to: "2026-12-31", timezone: "Europe/Berlin" });
    expect(Object.keys(data.breakdowns)).toEqual(["country", "region", "city"]);
    expect(data.breakdowns.country.slice(0, 2).map((row) => [row.value, row.label])).toEqual([
      ["US", "United States"],
      ["DE", "Germany"],
    ]);
    expect(data.breakdowns.region[0]).toMatchObject({ value: "California, US", label: "California, United States" });
    expect(data.breakdowns.city.map((row) => row.label ?? row.value)).toEqual([
      "Berlin, Berlin, Germany",
      "San Francisco, California, United States",
      "London, England, United Kingdom",
      "New York, New York, United States",
      null,
      "Nairobi, Nairobi County, Kenya",
      "Toronto, Ontario, Canada",
    ]);
    expect(data.notCollected).toEqual([]);
  });

  it("load Reports → Locations with the dimensions the site no longer collects", async () => {
    // GIVEN a site that stores the country only: the API marks region and city as not collected
    server.use(
      http.get("*/api/v1/sites/:site_id/stats/breakdown", ({ request }) => {
        const dimension = new URL(request.url).searchParams.get("dimension")!;
        return HttpResponse.json({
          site_id: siteId,
          environment: "production",
          range: { from: "2026-12-25", to: "2026-12-31", timezone: "Europe/Berlin" },
          dimension,
          ...(dimension === "country" ? {} : { not_collected: true }),
          rows: [],
          next_cursor: null,
        });
      }),
    );

    // WHEN
    const data = await getLocationData(siteId, { range: "7d" });

    // THEN
    expect(data.notCollected).toEqual(["region", "city"]);
  });

  it("load Reports → Engagement: the visit metrics with their change, and the pages in each order", async () => {
    const data = await getEngagementData(siteId, { range: "7d" });

    expect(data.range).toEqual({ from: "2026-12-25", to: "2026-12-31", timezone: "Europe/Berlin" });
    expect([data.visitDuration, data.bounceRate, data.viewsPerVisit]).toEqual([
      { value: 154, change: 0, changeUnit: "percent" },
      { value: 41, change: 0, changeUnit: "points" },
      { value: 0.96, change: -17.9, changeUnit: "percent" },
    ]);
    expect(data.pages.entries[0]).toEqual({ page: "/", entries: 2135, bounceRate: 42, exits: 1255, pageviews: 3086, timeOnPage: 42, scrollDepth: 46 });
    expect(data.pages.entries.map((page) => page.page)).toEqual(["/", "/docs", "/pricing", "/blog", "/about"]);
    expect(data.pages.pageviews.at(-1)).toMatchObject({ page: "/about", timeOnPage: null, scrollDepth: null });
  });

  it("load the Events page: custom events in total, per day and by name", async () => {
    const data = await getEventsData(siteId);

    expect(data.range).toEqual({ from: "2026-12-02", to: "2026-12-31", timezone: "Europe/Berlin" });
    // The same total and change as the dashboard's Custom events card.
    expect([data.total, data.change]).toEqual([23_088, 21.5]);
    expect(data.trend).toHaveLength(30);
    expect(data.trend[0]).toEqual({ date: "2026-12-02", customEvents: 381, previousCustomEvents: 324 });
    expect(data.trend.reduce((sum, p) => sum + p.customEvents, 0)).toBe(data.total);
    expect(data.names.map((n) => [n.name, n.customEvents, n.visitors, n.share])).toEqual([
      ["signup", 8773, 8071, 38],
      ["button_click", 7157, 4580, 31],
      ["download", 3925, 3179, 17],
      ["purchase", 2078, 2016, 9],
      ["newsletter", 1154, 1142, 5],
    ]);
    expect(data.moreNames).toBe(false);
  });

  it("say when the API has more event names than the first page", async () => {
    server.use(
      http.get("*/api/v1/sites/:site_id/stats/events", () =>
        HttpResponse.json({
          site_id: siteId,
          environment: "production",
          range: { preset: "30d", from: "2026-12-02", to: "2026-12-31", timezone: "Europe/Berlin", days: 30 },
          rows: [{ name: "signup", custom_events: 4, visitors: 3 }],
          next_cursor: "eyJyIjoxfQ",
        }),
      ),
    );

    expect(await getEventsData(siteId)).toMatchObject({ moreNames: true, names: [{ name: "signup", share: 100 }] });
  });

  it("load the Events page of one day by the hour", async () => {
    const data = await getEventsData(siteId, { range: "today" });

    expect(data.trend).toHaveLength(24);
    expect(data.trend[14]).toMatchObject({ date: "2026-12-31T14:00" });
  });

  it("read the visitors now, or null when the API cannot answer", async () => {
    expect(await getVisitorsNow(siteId)).toBe(23);

    server.use(http.get("*/api/v1/sites/:site_id/stats/realtime", () => HttpResponse.json({}, { status: 503 })));
    expect(await getVisitorsNow(siteId)).toBeNull();
  });

  it("select the site of the URL, or the first site", async () => {
    expect((await getCurrentSite("0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01"))?.name).toBe("Open Metrics");
    expect((await getCurrentSite("not-a-site-of-the-organization"))?.name).toBe("Open Metrics");
    expect((await getCurrentSite(null))?.name).toBe("Open Metrics");
  });

  it("load the user, websites and usage", async () => {
    expect(await getCurrentUser()).toEqual({ name: "Noah", fullName: "Noah Tayebwa", email: "noah@example.com", initial: "N" });
    // The cards count this month by today's date; the mock's ledger has December up to the 12th.
    vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-13T10:00:00Z") });
    try {
      expect(await getWebsites()).toEqual([
        {
          id: "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
          label: "open-metrics.com",
          environments: ["production", "staging"],
          name: "Open Metrics",
          addedOn: "2026-12-10",
          installation: "receiving",
          eventsThisMonth: 640_000,
        },
      ]);
    } finally {
      vi.useRealTimers();
    }
    expect(await getUsageSummary(new Date("2026-12-13T10:00:00Z"))).toEqual({
      eventsUsed: 640_000,
      countedThrough: "2026-12-12",
      history: [
        { month: "2026-08-01", events: 520_000 },
        { month: "2026-09-01", events: 600_000 },
        { month: "2026-10-01", events: 650_000 },
        { month: "2026-11-01", events: 690_000 },
        { month: "2026-12-01", events: 640_000 },
      ],
      period: {
        startsOn: "2026-12-01",
        endsOn: "2026-12-31",
        planName: "Early access",
        productionEvents: 600_000,
        nonProductionEvents: 40_000,
        productionAllowance: null,
        nonProductionAllowance: null,
        productionForecast: 1_550_000,
      },
    });
  });
});

describe("getWebsites", () => {
  const problem = (status: number, code: string) =>
    HttpResponse.json(
      { type: `https://docs.open-metrics.com/problems/${code}`, title: code, status, code, request_id: "test" },
      { status, headers: { "Content-Type": "application/problem+json" } },
    );

  it("shows the sites with an unknown status when the backend cannot read it", async () => {
    // GIVEN: for example ClickHouse is down
    server.use(http.get("*/api/v1/sites/:site_id/installation", () => problem(503, "service_unavailable")));

    // WHEN
    const websites = await getWebsites();

    // THEN
    expect(websites.map((w) => [w.name, w.installation])).toEqual([["Open Metrics", "unknown"]]);
  });

  it("shows the sites without events this month when the backend cannot read the usage", async () => {
    server.use(http.get("*/api/v1/organizations/:id/usage", () => problem(500, "internal_error")));

    expect((await getWebsites()).map((w) => [w.installation, w.eventsThisMonth])).toEqual([["receiving", null]]);
  });

  it("still fails for other errors", async () => {
    server.use(http.get("*/api/v1/sites/:site_id/installation", () => problem(403, "forbidden")));

    await expect(getWebsites()).rejects.toMatchObject({ code: "forbidden" });
  });

  it("still fails for other errors of the usage", async () => {
    server.use(http.get("*/api/v1/organizations/:id/usage", () => problem(403, "forbidden")));

    await expect(getWebsites()).rejects.toMatchObject({ code: "forbidden" });
  });
});

describe("getSiteSettings", () => {
  it("loads a site with its tracking keys", async () => {
    const settings = await getSiteSettings("0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01");

    expect(settings?.site.name).toBe("Open Metrics");
    expect(settings?.trackingKeys.map((key) => key.environment)).toEqual(["production", "staging"]);
  });

  it("is undefined for a site the user cannot see", async () => {
    expect(await getSiteSettings("0193b9f0-0000-7000-8000-000000000000")).toBeUndefined();
  });

  it("fails on other errors, for the error page", async () => {
    server.use(
      http.get("*/api/v1/sites/:site_id", () =>
        HttpResponse.json(
          { type: "https://docs.open-metrics.com/problems/internal_error", title: "x", status: 500, code: "internal_error", request_id: "t" },
          { status: 500, headers: { "Content-Type": "application/problem+json" } },
        ),
      ),
    );

    await expect(getSiteSettings("0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01")).rejects.toThrow();
  });
});

describe("data functions while the backend lacks the stats and usage APIs", () => {
  // Before the stats and usage APIs exist, the backend answers their routes with 404 unknown_endpoint.
  const missingRoute = () =>
    HttpResponse.json(
      { type: "https://docs.open-metrics.com/problems/unknown_endpoint", title: "Endpoint not found", status: 404, code: "unknown_endpoint", request_id: "t" },
      { status: 404, headers: { "Content-Type": "application/problem+json" } },
    );
  // Spring's default body, without a reason code.
  const plainMissingRoute = () => HttpResponse.json({ status: 404, error: "Not Found" }, { status: 404 });
  const siteNotFound = () =>
    HttpResponse.json(
      { type: "https://docs.open-metrics.com/problems/not_found", title: "Resource not found", status: 404, code: "not_found" },
      { status: 404, headers: { "Content-Type": "application/problem+json" } },
    );

  it("show an empty dashboard", async () => {
    server.use(http.get("*/api/v1/sites/:site_id/stats/*", missingRoute));

    expect(await getDashboardData("0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01")).toEqual(emptyDashboard);
    expect(await getOverviewData("0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01")).toEqual(emptyOverview);
    expect(await getEventsData("0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01")).toEqual(emptyEvents);
    expect(await getAcquisitionData("0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01")).toEqual(emptyAcquisition);
    expect(await getEngagementData("0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01")).toEqual(emptyEngagement);
    expect(await getLocationData("0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01")).toEqual(emptyLocations);
  });

  it("also treat a 404 without a reason code as a missing endpoint", async () => {
    server.use(http.get("*/api/v1/sites/:site_id/stats/*", plainMissingRoute));

    expect(await getDashboardData("0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01")).toEqual(emptyDashboard);
  });

  it("still fail for a site that does not exist", async () => {
    server.use(http.get("*/api/v1/sites/:site_id/stats/*", siteNotFound));

    await expect(getDashboardData("0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01")).rejects.toMatchObject({ code: "not_found" });
    await expect(getOverviewData("0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01")).rejects.toMatchObject({ code: "not_found" });
  });
});
