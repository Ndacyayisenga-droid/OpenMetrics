import { describe, expect, it } from "vitest";
import { isIsoDate, isSingleDay, loadRangeParams, toRangeQuery } from "@/lib/search-params";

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
