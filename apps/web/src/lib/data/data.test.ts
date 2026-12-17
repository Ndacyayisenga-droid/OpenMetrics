import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { server } from "@/mocks/node";
import { getCurrentUser } from "@/lib/data/me";
import { getCurrentSite, getSiteSettings, getWebsites } from "@/lib/data/sites";
import { emptyDashboard, getDashboardData, getDashboardForRange } from "@/lib/data/stats";
import { getUsageSummary } from "@/lib/data/usage";

const siteId = "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01";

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
    expect(data.stats.slice(0, 2).map((s) => [s.id, s.value, s.change])).toEqual([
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

    expect(await getDashboardForRange(siteId, { range: "custom", from: "2026-12-01", to: "2027-01-01" })).toBeNull();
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

    await expect(getDashboardForRange(siteId, { range: "30d" })).rejects.toMatchObject({ code: "not_found" });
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
      ["avgDailyVisitors", 16_136.1, 23.1],
      ["pageviews", 679_100, 21.5],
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
    expect(data.traffic).toHaveLength(30);
  });

  it("select the site of the URL, or the first site", async () => {
    expect((await getCurrentSite("0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01"))?.name).toBe("Open Metrics");
    expect((await getCurrentSite("not-a-site-of-the-organization"))?.name).toBe("Open Metrics");
    expect((await getCurrentSite(null))?.name).toBe("Open Metrics");
  });

  it("load the user, websites and usage", async () => {
    expect(await getCurrentUser()).toEqual({ name: "Noah", fullName: "Noah Tayebwa", email: "noah@example.com", initial: "N" });
    expect(await getWebsites()).toEqual([
      {
        id: "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
        label: "open-metrics.com",
        name: "Open Metrics",
        addedOn: "2026-12-10",
        installation: "receiving",
      },
    ]);
    expect(await getUsageSummary(new Date("2026-12-13T10:00:00Z"))).toEqual({
      eventsUsed: 640_000,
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

  it("still fails for other errors", async () => {
    server.use(http.get("*/api/v1/sites/:site_id/installation", () => problem(403, "forbidden")));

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

  it("show an empty dashboard and no usage", async () => {
    server.use(http.get("*/api/v1/sites/:site_id/stats/*", missingRoute), http.get("*/api/v1/organizations/:id/usage", missingRoute));

    expect(await getDashboardData("0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01")).toEqual(emptyDashboard);
    expect(await getUsageSummary(new Date("2026-12-13T10:00:00Z"))).toEqual({ eventsUsed: 0, history: [] });
  });

  it("also treat a 404 without a reason code as a missing endpoint", async () => {
    server.use(http.get("*/api/v1/sites/:site_id/stats/*", plainMissingRoute), http.get("*/api/v1/organizations/:id/usage", plainMissingRoute));

    expect(await getDashboardData("0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01")).toEqual(emptyDashboard);
    expect(await getUsageSummary(new Date("2026-12-13T10:00:00Z"))).toEqual({ eventsUsed: 0, history: [] });
  });

  it("still fail for a site that does not exist", async () => {
    server.use(http.get("*/api/v1/sites/:site_id/stats/*", siteNotFound));

    await expect(getDashboardData("0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01")).rejects.toMatchObject({ code: "not_found" });
  });
});
