import { http, HttpResponse } from "msw";
import { afterEach, describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import { getCurrentUser } from "@/lib/data/me";
import { getCurrentSite, getSiteSettings, getWebsites } from "@/lib/data/sites";
import {
  emptyAcquisition,
  emptyDashboard,
  emptyEngagement,
  emptyEvents,
  emptyLocations,
  expectedPeriod,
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
    expect(data.traffic[0]).toEqual({ date: "2026-12-01", visitors: 5200, pageviews: 9400 });
  });

  it("is empty without a site", async () => {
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

    await expect(getDashboardForRange(site, { range: "30d" })).rejects.toMatchObject({ code: "not_found" });
    await expect(getEventsForRange(site, { range: "30d" })).rejects.toMatchObject({ code: "not_found" });
    await expect(getAcquisitionForRange(site, { range: "30d" })).rejects.toMatchObject({ code: "not_found" });
    await expect(getEngagementForRange(site, { range: "30d" })).rejects.toMatchObject({ code: "not_found" });
    await expect(getLocationsForRange(site, { range: "30d" })).rejects.toMatchObject({ code: "not_found" });
  });
});

describe("the period the stats API resolves a range to", () => {
  // 23:30 UTC on 31 December is already 1 January in Berlin.
  const now = new Date("2026-12-31T23:30:00Z");

  it.each([
    [{ range: "today" }, { from: "2027-01-01", days: 1 }],
    [{ range: "yesterday" }, { from: "2026-12-31", days: 1 }],
    [{ range: "7d" }, { from: "2026-12-26", days: 7 }],
    [{ range: "30d" }, { from: "2026-12-03", days: 30 }],
    [{ range: "90d" }, { from: "2026-10-04", days: 90 }],
    [{ range: "month" }, { from: "2027-01-01", days: 1 }],
    [{ range: "last_month" }, { from: "2026-12-01", days: 31 }],
    [{ range: "custom", from: "2026-02-01", to: "2026-03-01" }, { from: "2026-02-01", days: 29 }],
  ] as const)("resolves %o on the site's date", (range, period) => {
    expect(expectedPeriod(range, "Europe/Berlin", now)).toEqual(period);
  });

  it("uses the site's timezone, not UTC", () => {
    expect(expectedPeriod({ range: "today" }, "UTC", now)).toEqual({ from: "2026-12-31", days: 1 });
    expect(expectedPeriod({ range: "last_month" }, "America/New_York", new Date("2026-03-01T03:00:00Z"))).toEqual({
      from: "2026-01-01",
      days: 31,
    });
  });

  it("is unknown for a timezone the runtime does not know", () => {
    expect(expectedPeriod({ range: "today" }, "Mars/Olympus_Mons", now)).toBeUndefined();
  });
});

describe("the previous period of the dashboard and the Events page", () => {
  // The mock's today is 31 December 2026 in Europe/Berlin.
  const mockToday = new Date("2026-12-31T12:00:00Z");

  /**
   * Records each aggregate request as it starts. The current range's is held back a moment before the mock answers
   * it, so a previous period requested only after that answer would come after "current answered".
   */
  function recordAggregates() {
    const timeline: string[] = [];
    server.use(
      http.get("*/api/v1/sites/:site_id/stats/aggregate", async ({ request }) => {
        const query = new URL(request.url).searchParams;
        timeline.push(`start ${query.get("from") ?? query.get("range")}`);
        if (query.get("range") !== "custom") {
          await new Promise((resolve) => setTimeout(resolve, 20));
          timeline.push("current answered");
        }
        // Nothing returned: the mock's own handler answers.
      }),
    );
    return timeline;
  }

  afterEach(() => vi.useRealTimers());

  it("is requested alongside the range's own stats, with the same result", async () => {
    const sequential = await getDashboardData(siteId, { range: "7d" });
    vi.useFakeTimers({ toFake: ["Date"], now: mockToday });
    const timeline = recordAggregates();

    const data = (await getDashboardForRange(site, { range: "7d" }))!;

    expect(timeline.indexOf("start 2026-12-18")).toBeGreaterThanOrEqual(0);
    expect(timeline.indexOf("start 2026-12-18")).toBeLessThan(timeline.indexOf("current answered"));
    expect(timeline.filter((entry) => entry.startsWith("start"))).toHaveLength(2);
    expect(data.stats).toEqual(sequential.stats);
  });

  it("is requested again for the resolved dates when they are not the expected ones", async () => {
    const sequential = await getEventsData(siteId, { range: "7d" });
    // In Kiritimati (UTC+14) it is already 1 January, while the mock resolves the range on 31 December.
    vi.useFakeTimers({ toFake: ["Date"], now: mockToday });
    const timeline = recordAggregates();

    const data = (await getEventsForRange({ id: siteId, timezone: "Pacific/Kiritimati" }, { range: "7d" }))!;

    expect(timeline).toContain("start 2026-12-19");
    expect(timeline.at(-1)).toBe("start 2026-12-18");
    expect(data.change).toBe(sequential.change);
  });

  it("is requested again when only the number of days is not the expected one", async () => {
    const sequential = await getDashboardData(siteId, { range: "month" });
    // In Los Angeles it is still 30 December: the same month, one day less than the mock resolves.
    vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-31T05:00:00Z") });
    const timeline = recordAggregates();

    const data = (await getDashboardForRange({ id: siteId, timezone: "America/Los_Angeles" }, { range: "month" }))!;

    expect(timeline).toContain("start 2026-11-01");
    expect(timeline.at(-1)).toBe("start 2026-10-31");
    expect(data.stats).toEqual(sequential.stats);
  });
});

// The data functions against the mock API (src/mocks). The mock's stats add up its daily series
// (src/mocks/seeds.ts) for the requested range, so the cards, the trend and every range agree.
describe("data functions on the mock source", () => {
  it("load the dashboard of the current site", async () => {
    const site = await getCurrentSite();
    const data = await getDashboardData(site!.id);

    expect(data.stats.map((s) => [s.id, s.value, s.change])).toEqual([
      ["visitors", 484_084, 23.1],
      ["visits", 605_105, 23.1],
      ["pageviews", 679_100, 21.5],
      ["bounceRate", 41, 0],
      ["avgDailyVisitors", 16_136.1, 23.1],
      ["customEvents", 23_088, 21.5],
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

  it("pass the filters to every stats request, the previous period's included", async () => {
    // GIVEN: the mock keeps the share of visitors a filter matches in its 30-day breakdown, here DE's 18.7%
    const all = await getDashboardData(siteId, { range: "7d" }, "Europe/Berlin");

    // WHEN
    const germany = await getDashboardData(siteId, { range: "7d", filter: ["country:is:DE"] }, "Europe/Berlin");

    // THEN
    const visitors = (data: typeof all) => data.stats.find((stat) => stat.id === "visitors")!;
    expect(visitors(germany).value).toBe(Math.round(visitors(all).value! * 0.187));
    // Filtered against the filtered previous period, the change stays about the same.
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
  });

  it("load Reports → Engagement: the visit metrics with their change, and the pages in each order", async () => {
    const data = await getEngagementData(siteId, { range: "7d" }, "Europe/Berlin");

    expect(data.range).toEqual({ from: "2026-12-25", to: "2026-12-31", timezone: "Europe/Berlin" });
    expect([data.visitDuration, data.bounceRate, data.viewsPerVisit]).toEqual([
      { value: 154, change: 0 },
      { value: 41, change: 0 },
      { value: 0.96, change: -17.9 },
    ]);
    expect(data.pages.entries[0]).toEqual({ page: "/", entries: 2135, bounceRate: 42, exits: 1255, pageviews: 3086, timeOnPage: 42 });
    expect(data.pages.entries.map((page) => page.page)).toEqual(["/", "/docs", "/pricing", "/blog", "/about"]);
    expect(data.pages.pageviews.at(-1)).toMatchObject({ page: "/about", timeOnPage: null });
  });

  it("load the Events page: custom events in total, per day and by name", async () => {
    const data = await getEventsData(siteId);

    expect(data.range).toEqual({ from: "2026-12-02", to: "2026-12-31", timezone: "Europe/Berlin" });
    // The same total and change as the dashboard's Custom events card.
    expect([data.total, data.change]).toEqual([23_088, 21.5]);
    expect(data.trend).toHaveLength(30);
    expect(data.trend[0]).toEqual({ date: "2026-12-02", customEvents: 381 });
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
    expect(settings?.trackingKeys.map((key) => key.environment)).toEqual(["production"]);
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
  });
});
