import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { server } from "@/mocks/node";
import { emptyFunnels, getFunnelsData, getFunnelsForRange } from "@/lib/data/funnels";

const problem = (status: number, code: string) =>
  HttpResponse.json(
    { type: `https://docs.open-metrics.com/problems/${code}`, title: code, status, code, request_id: "test" },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

const range = { from: "2026-12-02", to: "2026-12-31", timezone: "Europe/Berlin" };

const funnel = (id: string, name: string) => ({
  id,
  name,
  steps: [
    { type: "pageview", path: "/", event_name: null },
    { type: "event", path: null, event_name: "signup" },
  ],
  created_at: "2026-12-20T10:00:00Z",
});

const stats = (funnelId: string) => ({
  site_id: "s",
  environment: "production",
  range,
  funnel_id: funnelId,
  name: "ignored",
  steps: [
    { type: "pageview", path: "/", event_name: null, visits: 300, conversion_rate: 1, drop_off: 0, drop_off_rate: null },
    { type: "event", path: null, event_name: "signup", visits: 37, conversion_rate: 0.123, drop_off: 263, drop_off_rate: 0.877 },
  ],
});

describe("getFunnelsData", () => {
  it("lists the funnels and loads the steps of the one the URL names, with the range and filters", async () => {
    // GIVEN
    let asked: { funnel: unknown; query: URLSearchParams } | undefined;
    server.use(
      http.get("*/api/v1/sites/:site_id/funnels", () =>
        HttpResponse.json({ data: [funnel("f-1", "Checkout"), funnel("f-2", "Signup")] }),
      ),
      http.get("*/api/v1/sites/:site_id/stats/funnels/:funnel_id", ({ request, params }) => {
        asked = { funnel: params.funnel_id, query: new URL(request.url).searchParams };
        return HttpResponse.json(stats(String(params.funnel_id)));
      }),
    );

    // WHEN
    const data = await getFunnelsData("site-funnels-1", { range: "30d", filter: ["country:is:DE"] }, "f-2");

    // THEN
    expect(asked?.funnel).toBe("f-2");
    expect(asked?.query.get("range")).toBe("30d");
    expect(asked?.query.getAll("filter")).toEqual(["country:is:DE"]);
    expect(data.range).toEqual(range);
    expect(data.funnels.map((f) => f.name)).toEqual(["Checkout", "Signup"]);
    expect(data.funnels[0].steps).toEqual([
      { type: "pageview", path: "/", eventName: null },
      { type: "event", path: null, eventName: "signup" },
    ]);
    expect(data.selected?.funnel.id).toBe("f-2");
    expect(data.selected?.steps).toEqual([
      { type: "pageview", path: "/", eventName: null, visits: 300, conversionRate: 100, dropOff: 0, dropOffRate: null },
      { type: "event", path: null, eventName: "signup", visits: 37, conversionRate: 12.3, dropOff: 263, dropOffRate: 87.7 },
    ]);
  });

  it("shows the first funnel when the URL names none of them", async () => {
    server.use(
      http.get("*/api/v1/sites/:site_id/funnels", () => HttpResponse.json({ data: [funnel("f-1", "Checkout")] })),
      http.get("*/api/v1/sites/:site_id/stats/funnels/:funnel_id", ({ params }) =>
        HttpResponse.json(stats(String(params.funnel_id))),
      ),
    );

    expect((await getFunnelsData("site-funnels-2", { range: "30d" }, "deleted")).selected?.funnel.id).toBe("f-1");
    expect((await getFunnelsData("site-funnels-3", { range: "30d" })).selected?.funnel.id).toBe("f-1");
  });

  it("is empty without funnels, without asking for stats", async () => {
    let statsAsked = false;
    server.use(
      http.get("*/api/v1/sites/:site_id/funnels", () => HttpResponse.json({ data: [] })),
      http.get("*/api/v1/sites/:site_id/stats/funnels/:funnel_id", () => {
        statsAsked = true;
        return problem(404, "not_found");
      }),
    );

    expect(await getFunnelsData("site-funnels-4", { range: "30d" })).toEqual(emptyFunnels);
    expect(statsAsked).toBe(false);
  });

  it("is empty while the backend lacks the funnels API, and fails for other errors", async () => {
    server.use(http.get("*/api/v1/sites/:site_id/funnels", () => problem(404, "unknown_endpoint")));
    expect(await getFunnelsData("site-funnels-5", { range: "30d" })).toEqual(emptyFunnels);

    server.use(http.get("*/api/v1/sites/:site_id/funnels", () => problem(503, "service_unavailable")));
    await expect(getFunnelsData("site-funnels-6", { range: "30d" })).rejects.toMatchObject({ code: "service_unavailable" });
  });
});

describe("getFunnelsForRange", () => {
  it("is empty without a site, and null for a range the stats API refuses", async () => {
    expect(await getFunnelsForRange(undefined, { range: "30d" })).toEqual(emptyFunnels);

    server.use(
      http.get("*/api/v1/sites/:site_id/funnels", () => HttpResponse.json({ data: [funnel("f-1", "Checkout")] })),
      http.get("*/api/v1/sites/:site_id/stats/funnels/:funnel_id", () => problem(422, "validation_failed")),
    );
    expect(await getFunnelsForRange({ id: "site-funnels-7" }, { range: "custom", from: "2026-12-01", to: "2027-01-01" }))
      .toBeNull();
  });
});
