import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { server } from "@/mocks/node";
import { emptyRevenue, getRevenueData, getRevenueForRange } from "@/lib/data/revenue";

const problem = (status: number, code: string) =>
  HttpResponse.json(
    { type: `https://docs.open-metrics.com/problems/${code}`, title: code, status, code, request_id: "test" },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

const amounts = (gross: string, refunds: string, net: string) => ({ gross, refunds, net });

describe("getRevenueData", () => {
  it("passes the range and filters and keeps the amounts as the API sends them", async () => {
    // GIVEN
    let query: URLSearchParams | undefined;
    server.use(
      http.get("*/api/v1/sites/:site_id/stats/revenue", ({ request }) => {
        query = new URL(request.url).searchParams;
        return HttpResponse.json({
          site_id: "site-revenue-1",
          environment: "production",
          range: { preset: "7d", from: "2026-12-07", to: "2026-12-08", timezone: "Europe/Berlin", days: 2 },
          reporting_currency: "USD",
          ...amounts("331.00", "29.00", "302.00"),
          revenue_events: 8,
          refund_events: 2,
          rates: { source: "ecb", first_date: "2026-12-07", last_date: "2026-12-08" },
          currencies: [
            { currency: "ARS", ...amounts("10.00", "0.00", "10.00"), revenue_events: 1, refund_events: 0, unconverted_events: 1 },
          ],
          days: [
            { date: "2026-12-07", ...amounts("175.00", "0.00", "175.00") },
            { date: "2026-12-08", ...amounts("156.00", "29.00", "127.00") },
          ],
        });
      }),
    );

    // WHEN
    const data = await getRevenueData("site-revenue-1", { range: "7d", filter: ["country:is:US"] });

    // THEN
    expect(query?.get("range")).toBe("7d");
    expect(query?.getAll("filter")).toEqual(["country:is:US"]);
    expect(data).toEqual({
      currency: "USD",
      total: amounts("331.00", "29.00", "302.00"),
      revenueEvents: 8,
      refundEvents: 2,
      rates: { from: "2026-12-07", to: "2026-12-08" },
      currencies: [{ currency: "ARS", ...amounts("10.00", "0.00", "10.00"), revenueEvents: 1, refundEvents: 0, unconvertedEvents: 1 }],
      days: [
        { date: "2026-12-07", ...amounts("175.00", "0.00", "175.00") },
        { date: "2026-12-08", ...amounts("156.00", "29.00", "127.00") },
      ],
      change: { gross: null, refunds: null, net: null },
      comparedWith: null,
    });
  });

  it("compares each total with the comparison range", async () => {
    // GIVEN
    let query: URLSearchParams | undefined;
    server.use(
      http.get("*/api/v1/sites/:site_id/stats/revenue", ({ request }) => {
        query = new URL(request.url).searchParams;
        return HttpResponse.json({
          site_id: "site-revenue-3",
          environment: "production",
          range: { preset: "7d", from: "2026-12-07", to: "2026-12-13", timezone: "Europe/Berlin", days: 7 },
          reporting_currency: "EUR",
          ...amounts("150.00", "0.00", "150.00"),
          revenue_events: 3,
          refund_events: 0,
          rates: null,
          currencies: [],
          days: [],
          comparison: {
            range: { preset: "custom", from: "2026-11-30", to: "2026-12-06", timezone: "Europe/Berlin", days: 7 },
            ...amounts("100.00", "10.00", "90.00"),
            revenue_events: 2,
            refund_events: 1,
          },
        });
      }),
    );

    // WHEN
    const data = await getRevenueData("site-revenue-3", { range: "7d" }, { compare: "previous_period" });

    // THEN
    expect(query?.get("compare")).toBe("previous_period");
    expect(data.change).toEqual({ gross: 50, refunds: -100, net: 66.7 });
    expect(data.comparedWith).toBe("the previous period");
  });

  it("has no rates when nothing needed converting", async () => {
    server.use(
      http.get("*/api/v1/sites/:site_id/stats/revenue", () =>
        HttpResponse.json({
          site_id: "site-revenue-2",
          environment: "production",
          range: { preset: "7d", from: "2026-12-07", to: "2026-12-07", timezone: "UTC", days: 1 },
          reporting_currency: "EUR",
          ...amounts("0.00", "0.00", "0.00"),
          revenue_events: 0,
          refund_events: 0,
          rates: null,
          currencies: [],
          days: [{ date: "2026-12-07", ...amounts("0.00", "0.00", "0.00") }],
        }),
      ),
    );

    expect((await getRevenueData("site-revenue-2", { range: "7d" })).rates).toBeNull();
  });

  it("is empty while the backend lacks the revenue endpoint, and fails for other errors", async () => {
    server.use(http.get("*/api/v1/sites/:site_id/stats/revenue", () => problem(404, "unknown_endpoint")));
    expect(await getRevenueData("site-revenue-3", { range: "30d" })).toEqual(emptyRevenue);

    server.use(http.get("*/api/v1/sites/:site_id/stats/revenue", () => problem(404, "not_found")));
    await expect(getRevenueData("site-revenue-4", { range: "30d" })).rejects.toMatchObject({ code: "not_found" });
  });
});

describe("getRevenueForRange", () => {
  it("is empty without a site, and null for a range the stats API refuses", async () => {
    expect(await getRevenueForRange(undefined, { range: "30d" })).toEqual(emptyRevenue);

    server.use(http.get("*/api/v1/sites/:site_id/stats/revenue", () => problem(422, "validation_failed")));
    expect(await getRevenueForRange({ id: "site-revenue-5" }, { range: "custom", from: "2026-12-01", to: "2027-01-01" })).toBeNull();
  });
});
