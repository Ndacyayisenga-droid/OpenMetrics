import { describe, expect, it } from "vitest";
import { getCurrentUser } from "@/lib/data/me";
import { getCurrentSite, getWebsites } from "@/lib/data/sites";
import { getDashboardData } from "@/lib/data/stats";
import { getUsageSummary } from "@/lib/data/usage";

// The data functions against the in-memory mock source. The prototype showed these values
// before the data layer existed; the pages must keep showing them.
describe("data functions on the mock source", () => {
  it("load the dashboard of the current site", async () => {
    const site = await getCurrentSite();
    const data = await getDashboardData(site!.id);

    expect(data.stats.map((s) => [s.id, s.value, s.change])).toEqual([
      ["visitors", 48_750, 12.5],
      ["avgDailyVisitors", 1625, 14.3],
      ["pageviews", 142_320, 16.8],
      ["customEvents", 4892, 20.1],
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

  it("load the user, websites and usage", async () => {
    expect(await getCurrentUser()).toEqual({ name: "Noah", fullName: "Noah Tayebwa", email: "noah@example.com", initial: "N" });
    expect(await getWebsites()).toEqual([{ domain: "open-metrics.com", addedOn: "2026-12-10", events: 640_000, active: true }]);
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
