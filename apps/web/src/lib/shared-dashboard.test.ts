import { operationExamples, type Schemas } from "@openmetrics/api-client";
import { describe, expect, it } from "vitest";
import { sharedRange, toSharedView } from "@/lib/shared-dashboard";

const EXAMPLE = Object.values(operationExamples.viewSharedDashboard.examples)[0] as Schemas["SharedDashboard"];

describe("sharedRange", () => {
  it("takes a preset of the link's menu and falls back to the last 30 days", () => {
    expect(sharedRange("7d")).toBe("7d");
    expect(sharedRange("last_month")).toBe("last_month");
    expect(sharedRange("custom")).toBe("30d");
    expect(sharedRange(["7d", "90d"])).toBe("30d");
    expect(sharedRange(undefined)).toBe("30d");
  });
});

describe("toSharedView", () => {
  it("maps every view of the contract's example", () => {
    // WHEN
    const view = toSharedView(EXAMPLE);

    // THEN
    expect(view.siteName).toBe("example.com");
    expect(view.stats?.map((metric) => metric.id)).toEqual(["visitors", "visits", "pageviews", "bounceRate"]);
    expect(view.stats?.[0]).toMatchObject({ value: 11840, comparedWith: "the previous period" });
    expect(view.stats?.[0].change).toBeCloseTo(7.9, 1);
    expect(view.stats?.[3]).toMatchObject({ value: 41.8, format: "percent" });
    expect(view.traffic).toHaveLength(7);
    expect(view.channels?.[0]).toMatchObject({ value: "organic_search", visitors: 4980 });
    expect(view.sources?.map((row) => row.value)).toEqual(["google.com", "news.ycombinator.com", "github.com"]);
    expect(view.pages?.map((row) => row.value)).toEqual(["/", "/pricing", "/docs"]);
    expect(view.countries?.[0]).toMatchObject({ code: "DE", name: "Germany" });
    expect(view.places?.[0]).toMatchObject({ value: "DE", label: "Germany" });
    expect(view.devices?.map((device) => device.key)).toEqual(["desktop", "mobile", "tablet"]);
    expect(view.browsers?.[0]).toMatchObject({ value: "Chrome" });
    expect(view.os?.[0]).toMatchObject({ value: "Windows" });
    expect(view.goals).toEqual([{ name: "Signup", conversions: 412, total: 14620, rate: 2.8 }]);
  });

  it("leaves out the views a link does not share", () => {
    // WHEN
    const view = toSharedView({
      ...EXAMPLE,
      sections: ["pages"],
      aggregate: null,
      timeseries: null,
      conversions: null,
      breakdowns: EXAMPLE.breakdowns.filter((breakdown) => breakdown.dimension === "page"),
    });

    // THEN
    expect(Object.keys(view).sort()).toEqual(["pages", "range", "siteName"]);
  });
});
