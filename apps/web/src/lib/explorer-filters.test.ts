import { describe, expect, it } from "vitest";
import type { ExplorerEvent } from "@/lib/data/types";
import { filterQuery, hasFilters, matchesFilters, NO_FILTERS, toExplorerFilters } from "@/lib/explorer-filters";

const event = {
  page: { hostname: "example.com", path: "/Pricing/Teams" },
  country: "DE",
  properties: { plan: "pro", seats: 5, price: 9.5, trial: true, tags: ["a", "b"] },
} as unknown as ExplorerEvent;

describe("toExplorerFilters", () => {
  it("keeps valid filters and drops invalid ones", () => {
    expect(toExplorerFilters({ path: " /docs ", country: "de", property: "plan:pro", window: "24h" })).toEqual({
      path: "/docs",
      country: "DE",
      property: "plan:pro",
      window: "24h",
    });
    expect(toExplorerFilters({ path: "", country: "Germany", property: "plan", window: "30d" })).toEqual(NO_FILTERS);
    expect(toExplorerFilters({ property: ":pro" }).property).toBeNull();
    expect(toExplorerFilters({ property: "url:https://example.com" }).property).toBe("url:https://example.com");
  });
});

describe("filterQuery", () => {
  it("names the filters as the contract does, the window for the list only", () => {
    const filters = { path: "/docs", country: "FR", property: "plan:pro", window: "1h" as const };
    expect(filterQuery(filters, { window: true })).toEqual({ path: "/docs", country: "FR", property: "plan:pro", window: "1h" });
    expect(filterQuery(filters, { window: false })).toEqual({ path: "/docs", country: "FR", property: "plan:pro" });
    expect(filterQuery(NO_FILTERS, { window: true })).toEqual({});
    expect(hasFilters(NO_FILTERS)).toBe(false);
    expect(hasFilters({ ...NO_FILTERS, window: "24h" })).toBe(true);
  });
});

describe("matchesFilters", () => {
  const match = (raw: Parameters<typeof toExplorerFilters>[0]) => matchesFilters(event, toExplorerFilters(raw));

  it("matches the path ignoring case, and the country", () => {
    expect(match({ path: "pricing" })).toBe(true);
    expect(match({ path: "/docs" })).toBe(false);
    expect(match({ country: "DE" })).toBe(true);
    expect(match({ country: "FR" })).toBe(false);
  });

  it("matches a property of each type as the backend does", () => {
    expect(match({ property: "plan:pro" })).toBe(true);
    expect(match({ property: "plan:Pro" })).toBe(false);
    expect(match({ property: "seats:5.0" })).toBe(true);
    expect(match({ property: "seats: 5" })).toBe(false);
    expect(match({ property: "price:9.50" })).toBe(true);
    expect(match({ property: "trial:true" })).toBe(true);
    expect(match({ property: "trial:false" })).toBe(false);
    expect(match({ property: "tags:b" })).toBe(true);
    expect(match({ property: "missing:x" })).toBe(false);
  });
});
