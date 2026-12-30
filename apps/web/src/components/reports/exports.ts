import {
  ACQUISITION_DIMENSIONS,
  LOCATION_DIMENSIONS,
  PAGE_SORTS,
  type AcquisitionData,
  type BreakdownShare,
  type EngagementData,
  type GoalsData,
  type LocationData,
  type OverviewData,
} from "@/lib/data/types";

/** A row of an export: column name to value; a missing value is an empty string. */
export type ExportRow = Record<string, string | number>;

/** The data of the Reports tabs that can be exported. */
export interface ReportsExportData {
  overview: OverviewData;
  acquisition: AcquisitionData;
  engagement: EngagementData;
  locations: LocationData;
  conversions: GoalsData;
}

const breakdownRows = (dimension: string, rows: readonly BreakdownShare[]): ExportRow[] =>
  rows.map((row) => ({
    dimension,
    value: row.value ?? "",
    label: row.label ?? row.value ?? "",
    ...(row.visits !== undefined && { visits: row.visits }),
    visitors: row.visitors,
    pageviews: row.pageviews,
    share: row.share,
  }));

const orEmpty = (value: number | string | null | undefined): string | number => value ?? "";

/**
 * The rows the open Reports tab shows, for its export, and the file name without extension; null for the tabs that
 * have none (Custom, which exports its own report, and Email reports).
 */
export function reportExport(tab: string, data: ReportsExportData): { rows: ExportRow[]; filename: string } | null {
  switch (tab) {
    case "overview":
      return {
        filename: "open-metrics-traffic",
        rows: data.overview.traffic.map(({ date, time, visitors, pageviews }) => ({
          date: time ? `${date}T${time}` : date,
          visitors,
          pageviews,
        })),
      };
    case "acquisition":
      return {
        filename: "open-metrics-acquisition",
        rows: ACQUISITION_DIMENSIONS.flatMap((dimension) => breakdownRows(dimension, data.acquisition.breakdowns[dimension])),
      };
    case "engagement":
      return {
        filename: "open-metrics-pages",
        // Every page that is in one of the lists, once, in the order of the first list (by entries).
        rows: [
          ...new Map(PAGE_SORTS.flatMap((sort) => data.engagement.pages[sort]).map((page) => [page.page, page])).values(),
        ].map((page) => ({
          page: page.page,
          entries: page.entries,
          bounce_rate: orEmpty(page.bounceRate),
          exits: page.exits,
          pageviews: page.pageviews,
          time_on_page: orEmpty(page.timeOnPage),
          scroll_depth: orEmpty(page.scrollDepth),
        })),
      };
    case "locations":
      return {
        filename: "open-metrics-locations",
        rows: LOCATION_DIMENSIONS.flatMap((dimension) => breakdownRows(dimension, data.locations.breakdowns[dimension])),
      };
    case "conversions":
      return {
        filename: "open-metrics-conversions",
        rows: data.conversions.goals.map((goal) => ({
          goal: goal.name,
          type: goal.type,
          target: goal.path ?? goal.eventName ?? "",
          count_by: goal.countBy,
          conversions: goal.conversions,
          total: goal.total,
          conversion_rate: orEmpty(goal.rate),
          change: orEmpty(goal.change),
          revenue: orEmpty(goal.revenue),
          currency: goal.revenue === null ? "" : orEmpty(data.conversions.currency),
        })),
      };
    default:
      return null;
  }
}
