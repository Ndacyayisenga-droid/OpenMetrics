import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { server } from "@/mocks/node";
import { emptyGoals, getGoalsData, getGoalsForRange } from "@/lib/data/goals";
import { getDashboardData } from "@/lib/data/stats";

const problem = (status: number, code: string) =>
  HttpResponse.json(
    { type: `https://docs.open-metrics.com/problems/${code}`, title: code, status, code, request_id: "test" },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

const goal = (id: string, name: string, type: string, target: { path?: string; event_name?: string }, countBy = "visits") => ({
  id,
  name,
  type,
  path: target.path ?? null,
  event_name: target.event_name ?? null,
  count_by: countBy,
  created_at: "2026-12-20T10:00:00Z",
  updated_at: "2026-12-20T10:00:00Z",
});

const conversion = (goalId: string, conversions: number, total: number, rate: number | null, revenue: string | null = null) => ({
  goal_id: goalId,
  name: "ignored",
  type: "event",
  count_by: "visits",
  conversions,
  total,
  conversion_rate: rate,
  revenue,
});

const range = { from: "2026-12-02", to: "2026-12-31", timezone: "Europe/Berlin" };

describe("getGoalsData", () => {
  it("joins each goal with its conversions in the range, the rate as a percentage", async () => {
    // GIVEN
    let query: URLSearchParams | undefined;
    server.use(
      http.get("*/api/v1/sites/:site_id/goals", () =>
        HttpResponse.json({
          data: [
            goal("g-1", "Pricing", "pageview", { path: "/pricing*" }),
            goal("g-2", "Signup", "event", { event_name: "signup" }, "visitors"),
            goal("g-3", "Purchase", "revenue", { event_name: "purchase" }),
            goal("g-4", "Created just now", "event", { event_name: "new" }),
          ],
        }),
      ),
      http.get("*/api/v1/sites/:site_id/stats/conversions", ({ request }) => {
        query = new URL(request.url).searchParams;
        return HttpResponse.json({
          range,
          reporting_currency: "EUR",
          goals: [conversion("g-2", 1, 3, 0.333), conversion("g-1", 4, 10, 0.4), conversion("g-3", 2, 10, 0.2, "59.80")],
        });
      }),
    );

    // WHEN
    const data = await getGoalsData("site-goals-1", { range: "30d", filter: ["country:is:DE"] });

    // THEN
    expect(query?.get("range")).toBe("30d");
    expect(query?.getAll("filter")).toEqual(["country:is:DE"]);
    const none = { revenue: null, revenueChange: null };
    expect(data).toEqual({
      range,
      comparedWith: null,
      currency: "EUR",
      goals: [
        { id: "g-1", name: "Pricing", type: "pageview", path: "/pricing*", eventName: null, countBy: "visits", conversions: 4, total: 10, rate: 40, change: null, ...none },
        { id: "g-2", name: "Signup", type: "event", path: null, eventName: "signup", countBy: "visitors", conversions: 1, total: 3, rate: 33.3, change: null, ...none },
        { id: "g-3", name: "Purchase", type: "revenue", path: null, eventName: "purchase", countBy: "visits", conversions: 2, total: 10, rate: 20, change: null, revenue: "59.80", revenueChange: null },
        // Created between the two requests: listed, without conversions until the next load.
        { id: "g-4", name: "Created just now", type: "event", path: null, eventName: "new", countBy: "visits", conversions: 0, total: 0, rate: null, change: null, ...none },
      ],
    });
  });

  it("compares each goal's conversions with the comparison range, and sends the comparison", async () => {
    // GIVEN
    let query: URLSearchParams | undefined;
    server.use(
      http.get("*/api/v1/sites/:site_id/goals", () =>
        HttpResponse.json({ data: [goal("g-1", "Pricing", "pageview", { path: "/pricing" }), goal("g-2", "Signup", "event", { event_name: "signup" })] }),
      ),
      http.get("*/api/v1/sites/:site_id/stats/conversions", ({ request }) => {
        query = new URL(request.url).searchParams;
        return HttpResponse.json({
          range,
          goals: [conversion("g-1", 6, 10, 0.6), conversion("g-2", 3, 10, 0.3)],
          comparison: {
            range: { ...range, from: "2026-11-02", to: "2026-12-01" },
            goals: [
              { goal_id: "g-1", conversions: 4, total: 10, conversion_rate: 0.4 },
              { goal_id: "g-2", conversions: 0, total: 10, conversion_rate: 0 },
            ],
          },
        });
      }),
    );

    // WHEN
    const data = await getGoalsData("site-goals-1", { range: "30d" }, { compare: "previous_period" });

    // THEN: +50 % for Pricing; a rise from nothing has no percentage
    expect(query?.get("compare")).toBe("previous_period");
    expect(data.goals.map((row) => [row.name, row.change])).toEqual([
      ["Pricing", 50],
      ["Signup", null],
    ]);
    expect(data.comparedWith).toBe("the previous period");
  });

  it("compares a revenue goal's revenue with the comparison range", async () => {
    // GIVEN a revenue goal with 30.00 before and 45.00 now, and one created between the two requests
    server.use(
      http.get("*/api/v1/sites/:site_id/goals", () =>
        HttpResponse.json({
          data: [
            goal("g-1", "Purchase", "revenue", { event_name: "purchase" }),
            goal("g-2", "Upgrade", "revenue", { event_name: "upgrade" }),
          ],
        }),
      ),
      http.get("*/api/v1/sites/:site_id/stats/conversions", () =>
        HttpResponse.json({
          range,
          reporting_currency: "USD",
          goals: [conversion("g-1", 3, 10, 0.3, "45.00")],
          comparison: {
            range: { ...range, from: "2026-11-02", to: "2026-12-01" },
            goals: [{ goal_id: "g-1", conversions: 2, total: 10, conversion_rate: 0.2, revenue: "30.00" }],
          },
        }),
      ),
    );

    // WHEN
    const data = await getGoalsData("site-goals-1", { range: "30d" }, { compare: "previous_period" });

    // THEN +50 %; the new goal has no revenue yet, and no change
    expect(data.currency).toBe("USD");
    expect(data.goals.map((row) => [row.name, row.revenue, row.revenueChange])).toEqual([
      ["Purchase", "45.00", 50],
      ["Upgrade", "0.00", null],
    ]);
  });

  it("has no goals while the backend lacks the goals API", async () => {
    server.use(
      http.get("*/api/v1/sites/:site_id/goals", () => problem(404, "unknown_endpoint")),
      http.get("*/api/v1/sites/:site_id/stats/conversions", () => problem(404, "unknown_endpoint")),
    );

    expect(await getGoalsData("site-goals-2", { range: "30d" })).toEqual(emptyGoals);
  });

  it("fails for other errors", async () => {
    server.use(http.get("*/api/v1/sites/:site_id/stats/conversions", () => problem(404, "not_found")));

    await expect(getGoalsData("site-goals-3", { range: "30d" })).rejects.toMatchObject({ code: "not_found" });
  });
});

describe("getGoalsForRange", () => {
  it("is empty without a site", async () => {
    expect(await getGoalsForRange(undefined, { range: "30d" })).toEqual(emptyGoals);
  });

  it("is null for a range the stats API refuses", async () => {
    server.use(http.get("*/api/v1/sites/:site_id/stats/conversions", () => problem(422, "validation_failed")));

    expect(await getGoalsForRange({ id: "site-goals-4" }, { range: "custom", from: "2026-12-01", to: "2027-01-01" })).toBeNull();
  });
});

describe("the dashboard's Conversions card", () => {
  const ids = async (siteId: string) => (await getDashboardData(siteId)).stats.map((stat) => stat.id);

  it("adds up the conversions of all goals, in place of Custom events", async () => {
    // GIVEN
    server.use(
      http.get("*/api/v1/sites/:site_id/stats/conversions", () =>
        HttpResponse.json({ range, goals: [conversion("g-1", 4, 10, 0.4), conversion("g-2", 1, 3, 0.333)] }),
      ),
    );

    // WHEN
    const { stats } = await getDashboardData("site-goals-5");

    // THEN
    expect(stats.map((stat) => stat.id)).toEqual([
      "visitors",
      "visits",
      "pageviews",
      "bounceRate",
      "visitDuration",
      "viewsPerVisit",
      "avgDailyVisitors",
      "conversions",
    ]);
    expect(stats.at(-1)).toMatchObject({ labelKey: "stats.conversions", glossary: "conversions", value: 5, change: null, trend: [] });
  });

  it("is not shown without goals, nor without the goals API", async () => {
    server.use(http.get("*/api/v1/sites/:site_id/stats/conversions", () => HttpResponse.json({ range, goals: [] })));
    expect((await ids("site-goals-6")).at(-1)).toBe("customEvents");

    server.use(http.get("*/api/v1/sites/:site_id/stats/conversions", () => problem(404, "unknown_endpoint")));
    const stats = await getDashboardData("site-goals-7");
    expect(stats.stats.at(-1)?.id).toBe("customEvents");
    // The rest of the dashboard still loads.
    expect(stats.countries.length).toBeGreaterThan(0);
  });

  it("fails the dashboard for other errors of the conversions", async () => {
    server.use(http.get("*/api/v1/sites/:site_id/stats/conversions", () => problem(503, "service_unavailable")));

    await expect(getDashboardData("site-goals-8")).rejects.toMatchObject({ code: "service_unavailable" });
  });
});
