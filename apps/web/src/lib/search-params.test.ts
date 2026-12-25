import { describe, expect, it } from "vitest";
import {
  forSite,
  isIsoDate,
  isSingleDay,
  loadCompareParams,
  loadEnvironmentParam,
  loadRangeParams,
  toCompareQuery,
  toEnvironmentQuery,
  toRangeQuery,
  withSite,
} from "@/lib/search-params";

describe("isIsoDate", () => {
  it.each(["2026-12-31", "2028-02-29"])("accepts the calendar date %s", (value) => {
    expect(isIsoDate(value)).toBe(true);
  });

  it.each(["2026-02-30", "2026-13-01", "2026-12-1", "31.12.2026", "2026-12-31T00:00", ""])(
    "refuses %j",
    (value) => {
      expect(isIsoDate(value)).toBe(false);
    },
  );
});

describe("loadRangeParams", () => {
  it("reads the default range without parameters", () => {
    expect(loadRangeParams(new URLSearchParams())).toEqual({ range: "30d", from: null, to: null });
  });

  it("reads a custom range and drops dates that are not dates", () => {
    expect(loadRangeParams(new URLSearchParams("range=custom&from=2026-12-01&to=2026-12-40"))).toEqual({
      range: "custom",
      from: "2026-12-01",
      to: null,
    });
  });

  it("reads an unknown preset as the default range", () => {
    expect(loadRangeParams(new URLSearchParams("range=365d")).range).toBe("30d");
  });
});

describe("toRangeQuery", () => {
  it("passes a preset on without dates", () => {
    expect(toRangeQuery({ range: "7d", from: "2026-12-01", to: "2026-12-02" })).toEqual({ range: "7d" });
  });

  it("passes a custom range on with both dates, also a single day", () => {
    expect(toRangeQuery({ range: "custom", from: "2026-12-01", to: "2026-12-07" })).toEqual({
      range: "custom",
      from: "2026-12-01",
      to: "2026-12-07",
    });
    expect(toRangeQuery({ range: "custom", from: "2026-12-07", to: "2026-12-07" })).toEqual({
      range: "custom",
      from: "2026-12-07",
      to: "2026-12-07",
    });
  });

  it.each([
    { from: null, to: "2026-12-07" },
    { from: "2026-12-01", to: null },
    { from: "2026-12-08", to: "2026-12-07" },
  ])("falls back to the default range for a custom range from $from to $to", ({ from, to }) => {
    expect(toRangeQuery({ range: "custom", from, to })).toEqual({ range: "30d" });
  });
});

describe("toCompareQuery", () => {
  it("compares with the previous period without a comparison in the URL", () => {
    expect(toCompareQuery(loadCompareParams({}))).toEqual({ compare: "previous_period" });
    expect(toCompareQuery(loadCompareParams({ compare: "nonsense" }))).toEqual({ compare: "previous_period" });
  });

  it("keeps a preset and drops the dates it does not use", () => {
    expect(toCompareQuery({ compare: "previous_year", compare_from: "2026-12-01", compare_to: "2026-12-07" })).toEqual({
      compare: "previous_year",
    });
  });

  it("asks for no comparison with none", () => {
    expect(toCompareQuery({ compare: "none", compare_from: null, compare_to: null })).toEqual({});
  });

  it("keeps a custom comparison with both dates in order, one day included", () => {
    expect(toCompareQuery({ compare: "custom", compare_from: "2026-12-01", compare_to: "2026-12-07" })).toEqual({
      compare: "custom",
      compare_from: "2026-12-01",
      compare_to: "2026-12-07",
    });
    expect(toCompareQuery({ compare: "custom", compare_from: "2026-12-07", compare_to: "2026-12-07" })).toMatchObject({
      compare: "custom",
    });
  });

  it.each([
    ["2026-12-01", null],
    [null, "2026-12-07"],
    ["2026-12-08", "2026-12-07"],
  ])("falls back to the previous period for a custom comparison from %j to %j", (from, to) => {
    expect(toCompareQuery({ compare: "custom", compare_from: from, compare_to: to })).toEqual({ compare: "previous_period" });
  });
});

describe("isSingleDay", () => {
  it("is true for today, yesterday and a custom range of one day", () => {
    expect(isSingleDay({ range: "today" })).toBe(true);
    expect(isSingleDay({ range: "yesterday" })).toBe(true);
    expect(isSingleDay({ range: "custom", from: "2026-12-07", to: "2026-12-07" })).toBe(true);
  });

  it("is false for longer ranges", () => {
    expect(isSingleDay({ range: "7d" })).toBe(false);
    expect(isSingleDay({ range: "month" })).toBe(false);
    expect(isSingleDay({ range: "custom", from: "2026-12-06", to: "2026-12-07" })).toBe(false);
  });
});

describe("environment", () => {
  it("reads ?environment= and leaves production out of the stats request", async () => {
    expect(await loadEnvironmentParam(Promise.resolve({ environment: "staging" }))).toEqual({ environment: "staging" });
    expect(await loadEnvironmentParam(Promise.resolve({}))).toEqual({ environment: null });
    expect(toEnvironmentQuery("staging")).toEqual({ environment: "staging" });
    expect(toEnvironmentQuery("production")).toEqual({});
    expect(toEnvironmentQuery(null)).toEqual({});
  });

  it("keeps an environment the site has", () => {
    const query = { range: "7d" as const, environment: "staging" };
    expect(forSite(query, { environments: ["production", "staging"] })).toEqual(query);
  });

  it("drops an environment the site does not have, or without a site", () => {
    const query = { range: "7d" as const, filter: ["page:is:/"], environment: "preview" };
    expect(forSite(query, { environments: ["production", "staging"] })).toEqual({ range: "7d", filter: ["page:is:/"] });
    expect(forSite(query, undefined)).toEqual({ range: "7d", filter: ["page:is:/"] });
    expect(query.environment).toBe("preview");
  });
});

describe("withSite", () => {
  it("keeps the site and an environment other than production", () => {
    expect(withSite("/events", "site-1")).toBe("/events?site=site-1");
    expect(withSite("/events", "site-1", "staging")).toBe("/events?site=site-1&environment=staging");
    expect(withSite("/events", "site-1", "production")).toBe("/events?site=site-1");
    expect(withSite("/events", null, "staging")).toBe("/events?environment=staging");
    expect(withSite("/events", null)).toBe("/events");
  });
});
