import { describe, expect, it } from "vitest";
import { reportExport, type ReportsExportData } from "@/components/reports/exports";
import { emptyGoals } from "@/lib/data/goals";
import { emptyAcquisition, emptyEngagement, emptyLocations, emptyOverview } from "@/lib/data/stats";
import type { GoalRow } from "@/lib/data/types";

const page = (path: string, entries: number) => ({
  page: path,
  entries,
  bounceRate: null,
  exits: 1,
  pageviews: 2,
  timeOnPage: 30,
  scrollDepth: null,
});

const goal: GoalRow = {
  id: "g-1",
  name: "Purchase",
  type: "revenue",
  path: null,
  eventName: "purchase",
  countBy: "visits",
  conversions: 2,
  total: 10,
  rate: 20,
  change: null,
  revenue: "59.80",
  revenueChange: null,
};

const data: ReportsExportData = {
  overview: { ...emptyOverview, traffic: [{ date: "2026-12-08", time: "09:00", visitors: 3, pageviews: 4 }] },
  acquisition: emptyAcquisition,
  engagement: {
    ...emptyEngagement,
    pages: { entries: [page("/", 5), page("/docs", 2)], exits: [page("/docs", 2), page("/about", 0)], pageviews: [] },
  },
  locations: {
    ...emptyLocations,
    breakdowns: { ...emptyLocations.breakdowns, country: [{ value: "DE", label: "Germany", visitors: 4, pageviews: 6, share: 100 }] },
  },
  conversions: { ...emptyGoals, currency: "EUR", goals: [goal] },
};

describe("reportExport", () => {
  it("gives the traffic of Overview, with the hour of hourly points", () => {
    expect(reportExport("overview", data)).toEqual({
      filename: "open-metrics-traffic",
      rows: [{ date: "2026-12-08T09:00", visitors: 3, pageviews: 4 }],
    });
  });

  it("gives each page of Engagement's lists once, and an empty value where a page has none", () => {
    expect(reportExport("engagement", data)?.rows.map((row) => [row.page, row.bounce_rate, row.time_on_page])).toEqual([
      ["/", "", 30],
      ["/docs", "", 30],
      ["/about", "", 30],
    ]);
  });

  it("gives the locations with their labels, and the goals with revenue goals' revenue and currency", () => {
    expect(reportExport("locations", data)?.rows).toEqual([
      { dimension: "country", value: "DE", label: "Germany", visitors: 4, pageviews: 6, share: 100 },
    ]);
    expect(reportExport("conversions", data)?.rows).toEqual([
      {
        goal: "Purchase",
        type: "revenue",
        target: "purchase",
        count_by: "visits",
        conversions: 2,
        total: 10,
        conversion_rate: 20,
        change: "",
        revenue: "59.80",
        currency: "EUR",
      },
    ]);
  });

  it("adds the visits of a breakdown of visits", () => {
    const visits = {
      ...data,
      acquisition: {
        ...emptyAcquisition,
        count: "visits" as const,
        breakdowns: { ...emptyAcquisition.breakdowns, channel: [{ value: "direct", visitors: 2, pageviews: 5, visits: 3, share: 100 }] },
      },
    };
    expect(reportExport("acquisition", visits)?.rows).toEqual([
      { dimension: "channel", value: "direct", label: "direct", visits: 3, visitors: 2, pageviews: 5, share: 100 },
    ]);
  });

  it("has no export for Custom and Email reports", () => {
    expect(reportExport("custom", data)).toBeNull();
    expect(reportExport("email", data)).toBeNull();
  });
});
