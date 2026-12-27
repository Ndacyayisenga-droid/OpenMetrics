import { operationExamples } from "@openmetrics/api-client";
import { describe, expect, it } from "vitest";
import {
  ALLOWED,
  draftProblem,
  formatMetric,
  hoursAllowed,
  NEW_DRAFT,
  resultTable,
  toDefinition,
  toDraft,
  toggleMetric,
  withType,
  type ReportDraft,
  type ReportResults,
} from "@/lib/reports";

const example = (operation: "getReportResults" | "previewReport") =>
  Object.values(operationExamples[operation].examples ?? {})[0] as ReportResults;

describe("report drafts", () => {
  it("allows what the contract allows for each type", () => {
    expect(ALLOWED.breakdown.metrics).toEqual(["visitors", "pageviews"]);
    expect(ALLOWED.totals.metrics).toHaveLength(8);
    expect(ALLOWED.timeseries.metrics).not.toContain("visit_duration");
    expect(ALLOWED.totals.charts).toEqual(["number", "table"]);
  });

  it("keeps the metrics and chart a new type allows, and falls back to its first otherwise", () => {
    const draft: ReportDraft = { ...NEW_DRAFT, type: "totals", metrics: ["bounce_rate", "visit_duration"], chart: "table" };

    expect(withType(draft, "timeseries")).toMatchObject({ type: "timeseries", metrics: ["bounce_rate"], chart: "table" });
    expect(withType(draft, "breakdown")).toMatchObject({ type: "breakdown", metrics: ["visitors"], chart: "table" });
    expect(withType({ ...draft, chart: "number" }, "breakdown").chart).toBe("bar");
  });

  it("adds metrics in the builder's order and keeps the last one", () => {
    const one: ReportDraft = { ...NEW_DRAFT, type: "totals", metrics: ["visits"] };

    expect(toggleMetric(one, "visitors").metrics).toEqual(["visitors", "visits"]);
    expect(toggleMetric(one, "visits").metrics).toEqual(["visits"]);
    expect(toggleMetric({ ...one, metrics: ["visitors", "visits"] }, "visitors").metrics).toEqual(["visits"]);
  });

  it("allows hours for ranges of at most 7 days", () => {
    expect(hoursAllowed({ preset: "7d", from: "", to: "" })).toBe(true);
    expect(hoursAllowed({ preset: "30d", from: "", to: "" })).toBe(false);
    expect(hoursAllowed({ preset: "custom", from: "2026-12-01", to: "2026-12-07" })).toBe(true);
    expect(hoursAllowed({ preset: "custom", from: "2026-12-01", to: "2026-12-08" })).toBe(false);
  });

  it("names what keeps a draft from being shown", () => {
    expect(draftProblem(NEW_DRAFT)).toBeNull();
    expect(draftProblem({ ...NEW_DRAFT, preset: "custom", from: "2026-12-01" })).toBe("customReports.problem.customDates");
    expect(draftProblem({ ...NEW_DRAFT, preset: "custom", from: "2026-12-08", to: "2026-12-01" })).toBe(
      "customReports.problem.datesOrder",
    );
    expect(draftProblem({ ...NEW_DRAFT, type: "timeseries", interval: "hour" })).toBe("customReports.problem.hours");
    expect(draftProblem({ ...NEW_DRAFT, filters: [{ dimension: "page", operator: "is", value: " " }] })).toBe(
      "customReports.problem.filterValue",
    );
  });

  it("sends only the members of the draft's type", () => {
    const draft: ReportDraft = {
      ...NEW_DRAFT,
      type: "timeseries",
      interval: "hour",
      metrics: ["visitors", "pageviews"],
      filters: [{ dimension: "country", operator: "is", value: " DE " }],
      preset: "7d",
      from: "2026-01-01",
      chart: "line",
    };

    expect(toDefinition(draft)).toEqual({
      type: "timeseries",
      interval: "hour",
      metrics: ["visitors", "pageviews"],
      filters: ["country:is:DE"],
      range: { preset: "7d" },
      chart: "line",
    });
    expect(toDefinition({ ...NEW_DRAFT, limit: 500 })).toMatchObject({ dimension: "page", limit: 100 });
    expect(toDefinition({ ...NEW_DRAFT, preset: "custom", from: "2026-12-01", to: "2026-12-02" }).range).toEqual({
      preset: "custom",
      from: "2026-12-01",
      to: "2026-12-02",
    });
  });

  it("opens a saved definition as it was saved", () => {
    const definition = toDefinition({
      ...NEW_DRAFT,
      dimension: "country",
      filters: [{ dimension: "page", operator: "contains", value: "/docs:intro" }],
      limit: 5,
      chart: "table",
    });

    expect(toDefinition(toDraft(definition))).toEqual(definition);
  });
});

describe("report results", () => {
  it("shows a breakdown as a row per value, with the dimension and the chosen metrics", () => {
    const table = resultTable(example("getReportResults"), ["visitors"]);

    expect(table?.columns).toEqual(["Country", "Visitors"]);
    expect(table?.rows.map((row) => row.cells)).toEqual([
      ["DE", "412"],
      ["US", "187"],
      ["(none)", "12"],
    ]);
    expect(table?.points[0]).toEqual({ label: "DE", values: { visitors: 412, pageviews: 1290 } });
  });

  it("shows totals as a row per metric, formatted", () => {
    const results: ReportResults = {
      definition: { type: "totals", metrics: ["visitors", "bounce_rate"], range: { preset: "30d" }, chart: "number" },
      aggregate: {
        site_id: "s",
        environment: "production",
        range: { preset: "30d", from: "2026-11-28", to: "2026-12-27", timezone: "UTC", days: 30 },
        results: { visitors: { value: 1234 }, bounce_rate: { value: 0.4567 } },
      },
    };

    expect(resultTable(results, ["visitors", "bounce_rate"])?.rows.map((row) => row.cells)).toEqual([
      ["Visitors", "1,234"],
      ["Bounce rate", "45.7%"],
    ]);
  });

  it("shows a time series as a row per day or hour", () => {
    const results: ReportResults = {
      definition: { type: "timeseries", metrics: ["pageviews"], range: { preset: "today" }, chart: "line" },
      timeseries: {
        site_id: "s",
        environment: "production",
        range: { preset: "today", from: "2026-12-27", to: "2026-12-27", timezone: "UTC", days: 1 },
        interval: "hour",
        points: [
          { start: "2026-12-27T00:00:00Z", pageviews: 3, visitors: 2 },
          { start: "2026-12-27T01:00:00Z", pageviews: 0, visitors: 0 },
        ],
      },
    };

    const table = resultTable(results, ["pageviews"]);
    expect(table?.columns).toEqual(["Hour", "Pageviews"]);
    expect(table?.rows.map((row) => row.cells)).toEqual([
      ["2026-12-27 00:00", "3"],
      ["2026-12-27 01:00", "0"],
    ]);
  });

  it("formats rates, durations and averages", () => {
    expect(formatMetric("visit_duration", 125)).toBe("2m 5s");
    expect(formatMetric("visit_duration", 42)).toBe("42s");
    expect(formatMetric("views_per_visit", 2.456)).toBe("2.46");
    expect(formatMetric("visitors", null)).toBe("–");
  });
});
