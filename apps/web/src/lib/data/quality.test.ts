import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { server } from "@/mocks/node";
import { getDataQuality, receivedOf, shareOf } from "@/lib/data/quality";

const SITE = "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01";

describe("getDataQuality", () => {
  it("maps the contract's data quality, the unnamed rejections included", async () => {
    // WHEN
    const quality = await getDataQuality(SITE, null, 7);

    // THEN
    expect(quality.from).toBe("2026-12-20");
    expect(quality.to).toBe("2026-12-26");
    expect(quality.totals).toEqual({ stored: 18452, warned: 37, rejected: 112, duplicates: 64 });
    expect(quality.events[0]).toEqual({ eventName: "signup", stored: 812, warned: 37, rejected: 96, duplicates: 12 });
    expect(quality.events.map((event) => event.eventName)).toEqual(["signup", "pageview", null, "purchase"]);
    expect(quality.codes[0]).toEqual({ outcome: "rejected", code: "schema_violation", count: 96 });
    expect(quality.days).toHaveLength(5);
    expect(quality.days[0]).toEqual({ day: "2026-12-20", billable: 2611, duplicates: 9, rejected: 14 });
  });

  it("asks for the environment and range, leaving production out", async () => {
    // GIVEN
    const queries: string[] = [];
    server.use(
      http.get("*/api/v1/sites/:site_id/data-quality", ({ request }) => {
        queries.push(new URL(request.url).search);
        return HttpResponse.json({
          environment: "staging",
          from: "2026-12-26",
          to: "2026-12-26",
          totals: { stored: 0, warned: 0, rejected: 0, duplicates: 0 },
          events: [],
          codes: [],
          days: [],
        });
      }),
    );

    // WHEN
    await getDataQuality(SITE, "staging", 1);
    await getDataQuality(SITE, "production", 14);

    // THEN
    expect(queries).toEqual(["?environment=staging&days=1", "?days=14"]);
  });
});

describe("receivedOf and shareOf", () => {
  it("counts the received events and shares of them, 0 of nothing", () => {
    const counts = { stored: 90, warned: 5, rejected: 6, duplicates: 4 };
    expect(receivedOf(counts)).toBe(100);
    expect(shareOf(6, receivedOf(counts))).toBe(6);
    expect(shareOf(3, 0)).toBe(0);
  });
});
