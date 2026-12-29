import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { server } from "@/mocks/node";
import { getLiveData } from "@/lib/data/live";

describe("getLiveData", () => {
  it("maps the live activity of the contract's example", async () => {
    // WHEN: the mock API answers with the contract's example
    const live = await getLiveData("site-live-1");

    // THEN
    expect(live?.visitorsNow).toBe(7);
    expect(live?.asOf).toBe("2026-12-13T11:02:50Z");
    expect(live?.minutes).toHaveLength(30);
    expect(live?.minutes.at(-1)).toEqual({ minute: "2026-12-13T11:02:00Z", pageviews: 4, visitors: 3 });
    expect(live?.pages[0]).toEqual({ page: "/", visitors: 18, pageviews: 26 });
    expect(live?.sources.slice(0, 2)).toEqual([
      { source: null, visitors: 14 },
      { source: "google.com", visitors: 11 },
    ]);
  });

  it("is null when the backend cannot answer", async () => {
    // GIVEN
    server.use(
      http.get("*/api/v1/sites/:site_id/stats/live", () =>
        HttpResponse.json(
          { type: "x", title: "x", status: 503, code: "service_unavailable", request_id: "test" },
          { status: 503, headers: { "Content-Type": "application/problem+json" } },
        ),
      ),
    );

    // THEN
    expect(await getLiveData("site-live-2")).toBeNull();
  });

  it("asks for the environment, and for none for production", async () => {
    // GIVEN
    const asked: (string | null)[] = [];
    server.use(
      http.get("*/api/v1/sites/:site_id/stats/live", ({ request }) => {
        asked.push(new URL(request.url).searchParams.get("environment"));
        return HttpResponse.json({ visitors_now: 1, as_of: "2026-12-13T11:02:50Z", minutes: [], pages: [], sources: [] });
      }),
    );

    // WHEN
    await getLiveData("site-live-3", "staging");
    await getLiveData("site-live-3");

    // THEN
    expect(asked).toEqual(["staging", null]);
  });
});
