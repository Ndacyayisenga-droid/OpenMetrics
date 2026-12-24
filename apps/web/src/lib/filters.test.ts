import { describe, expect, it } from "vitest";
import { MAX_FILTERS, filterLabel, formatFilter, parseFilter, toFilterQuery, validFilters } from "@/lib/filters";

describe("filters", () => {
  it("reads a triple, with everything after the second colon as the value", () => {
    expect(parseFilter("country:is:DE")).toEqual({ dimension: "country", operator: "is", value: "DE" });
    expect(parseFilter("page:contains:/docs:intro")).toEqual({ dimension: "page", operator: "contains", value: "/docs:intro" });
    expect(formatFilter({ dimension: "region", operator: "is_not", value: "Bavaria, DE" })).toBe("region:is_not:Bavaria, DE");
  });

  it.each(["country", "country:is", "country:is:", "pathname:is:/", "country:equals:DE", "Country:is:DE", `page:is:/${"a".repeat(500)}`])(
    "refuses %j as the stats API would",
    (text) => {
      expect(parseFilter(text)).toBeNull();
    },
  );

  it("keeps only valid filters, once each, at most as many as the stats API accepts", () => {
    const many = Array.from({ length: MAX_FILTERS + 2 }, (_, i) => `page:is:/${i}`);

    expect(validFilters(["country:is:DE", "nonsense", "country:is:DE", "page:is:/"])).toEqual(["country:is:DE", "page:is:/"]);
    expect(validFilters(many)).toEqual(many.slice(0, MAX_FILTERS));
    expect(toFilterQuery([])).toEqual({});
    expect(toFilterQuery(["nonsense"])).toEqual({});
    expect(toFilterQuery(["device:is:mobile"])).toEqual({ filter: ["device:is:mobile"] });
  });

  it.each([
    ["country:is:DE", "Country is Germany"],
    ["region:is_not:Bavaria, DE", "Region is not Bavaria, Germany"],
    ["city:is:Munich, Bavaria, DE", "City is Munich, Bavaria, Germany"],
    ["country:contains:DE", "Country contains DE"],
    ["channel:is:organic_search", "Channel is Organic search"],
    ["device:is_not:mobile", "Device is not Mobile"],
    ["page:does_not_contain:/blog", "Page does not contain /blog"],
    ["medium:is:email", "UTM medium is email"],
  ])("names %s as %j", (text, label) => {
    expect(filterLabel(parseFilter(text)!)).toBe(label);
  });
});
