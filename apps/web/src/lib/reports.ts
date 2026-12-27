import type { Schemas } from "@openmetrics/api-client";
import { dimensionLabelKeys, FILTER_DIMENSIONS, formatFilter, MAX_FILTERS, type Filter, type FilterDimension } from "@/lib/filters";
import { formatNumber, t, type MessageKey } from "@/lib/messages";

// Custom reports (contracts/openapi.yaml, Reports tag and `ReportDefinition`): what the builder on Reports → Custom
// lets a member choose, with the allow-lists of each report type. The backend checks the same lists.

export type ReportType = Schemas["ReportType"];
export type ReportChart = Schemas["ReportChart"];
export type ReportMetric = Schemas["AggregateMetric"];
export type ReportPreset = Schemas["RangePreset"];
export type ReportDefinition = Schemas["ReportDefinition"];
export type ReportResults = Schemas["ReportResults"];

export const REPORT_TYPES = ["totals", "timeseries", "breakdown"] as const satisfies readonly ReportType[];

/** The metrics, in the builder's order. */
export const ALL_METRICS = [
  "visitors",
  "pageviews",
  "visits",
  "bounce_rate",
  "visit_duration",
  "views_per_visit",
  "custom_events",
  "average_daily_visitors",
] as const satisfies readonly ReportMetric[];

/** What each type allows: its metrics and charts, in the builder's order. */
export const ALLOWED: Record<ReportType, { metrics: readonly ReportMetric[]; charts: readonly ReportChart[] }> = {
  totals: { metrics: ALL_METRICS, charts: ["number", "table"] },
  timeseries: {
    metrics: ["visitors", "pageviews", "visits", "bounce_rate", "custom_events"],
    charts: ["line", "bar", "table"],
  },
  breakdown: { metrics: ["visitors", "pageviews"], charts: ["bar", "table"] },
};

export const REPORT_PRESETS = [
  "today",
  "yesterday",
  "7d",
  "30d",
  "90d",
  "month",
  "last_month",
  "custom",
] as const satisfies readonly ReportPreset[];

/** The presets short enough for hours whatever the day; a custom range may be too, up to this many days. */
export const HOURLY_PRESETS: readonly ReportPreset[] = ["today", "yesterday", "7d"];
export const MAX_HOURLY_DAYS = 7;

export const MAX_REPORT_NAME_LENGTH = 60;
export const DEFAULT_LIMIT = 10;
export const MAX_LIMIT = 100;

/** The builder's state: every choice, also those the current type does not use, so switching types keeps them. */
export interface ReportDraft {
  type: ReportType;
  dimension: FilterDimension;
  interval: "day" | "hour";
  metrics: ReportMetric[];
  filters: Filter[];
  preset: ReportPreset;
  from: string;
  to: string;
  limit: number;
  chart: ReportChart;
}

export const NEW_DRAFT: ReportDraft = {
  type: "breakdown",
  dimension: "page",
  interval: "day",
  metrics: ["visitors", "pageviews"],
  filters: [],
  preset: "30d",
  from: "",
  to: "",
  limit: DEFAULT_LIMIT,
  chart: "bar",
};

export const typeLabelKeys: Record<ReportType, MessageKey> = {
  totals: "customReports.type.totals",
  timeseries: "customReports.type.timeseries",
  breakdown: "customReports.type.breakdown",
};

export const chartLabelKeys: Record<ReportChart, MessageKey> = {
  number: "customReports.chart.number",
  line: "customReports.chart.line",
  bar: "customReports.chart.bar",
  table: "customReports.chart.table",
};

export const metricLabelKeys: Record<ReportMetric, MessageKey> = {
  visitors: "stats.visitors",
  pageviews: "stats.pageviews",
  visits: "stats.visits",
  bounce_rate: "stats.bounceRate",
  visit_duration: "customReports.metric.visitDuration",
  views_per_visit: "customReports.metric.viewsPerVisit",
  custom_events: "stats.customEvents",
  average_daily_visitors: "stats.avgDailyVisitors",
};

export const presetLabelKeys: Record<ReportPreset, MessageKey> = {
  today: "topbar.range.today",
  yesterday: "topbar.range.yesterday",
  "7d": "topbar.range.7d",
  "30d": "topbar.range.30d",
  "90d": "topbar.range.90d",
  month: "topbar.range.month",
  last_month: "topbar.range.last_month",
  custom: "customReports.range.custom",
};

/** Changes the type, keeping what still fits: the metrics it allows (or its first), and the chart if allowed. */
export function withType(draft: ReportDraft, type: ReportType): ReportDraft {
  const allowed = ALLOWED[type];
  const metrics = draft.metrics.filter((metric) => allowed.metrics.includes(metric));
  return {
    ...draft,
    type,
    metrics: metrics.length ? metrics : [allowed.metrics[0]],
    chart: allowed.charts.includes(draft.chart) ? draft.chart : allowed.charts[0],
  };
}

/** Adds or removes a metric; the last one stays, since a report shows at least one. */
export function toggleMetric(draft: ReportDraft, metric: ReportMetric): ReportDraft {
  if (draft.metrics.includes(metric)) {
    return draft.metrics.length === 1 ? draft : { ...draft, metrics: draft.metrics.filter((m) => m !== metric) };
  }
  return { ...draft, metrics: ALLOWED[draft.type].metrics.filter((m) => m === metric || draft.metrics.includes(m)) };
}

/** Days from `from` to `to`, both included; 0 if either is missing or `to` is before `from`. */
function days(from: string, to: string): number {
  if (!from || !to) return 0;
  const span = (Date.parse(`${to}T00:00:00Z`) - Date.parse(`${from}T00:00:00Z`)) / 86_400_000 + 1;
  return Number.isFinite(span) && span > 0 ? span : 0;
}

/** Whether hours may be chosen for the draft's range. */
export function hoursAllowed(draft: Pick<ReportDraft, "preset" | "from" | "to">): boolean {
  if (draft.preset === "custom") {
    const span = days(draft.from, draft.to);
    return span > 0 && span <= MAX_HOURLY_DAYS;
  }
  return HOURLY_PRESETS.includes(draft.preset);
}

/**
 * What keeps the draft from being previewed or saved, as a message; null if nothing. The backend checks again, so
 * this only spares requests it would refuse.
 */
export function draftProblem(draft: ReportDraft): MessageKey | null {
  if (draft.preset === "custom") {
    if (!draft.from || !draft.to) return "customReports.problem.customDates";
    if (days(draft.from, draft.to) === 0) return "customReports.problem.datesOrder";
  }
  if (draft.type === "timeseries" && draft.interval === "hour" && !hoursAllowed(draft)) {
    return "customReports.problem.hours";
  }
  if (draft.filters.some((filter) => !filter.value.trim())) return "customReports.problem.filterValue";
  if (draft.filters.length > MAX_FILTERS) return "customReports.problem.filterCount";
  return null;
}

/** The definition the API takes: only the members of the draft's type. */
export function toDefinition(draft: ReportDraft): ReportDefinition {
  const allowed = ALLOWED[draft.type];
  const definition: ReportDefinition = {
    type: draft.type,
    metrics: draft.metrics.filter((metric) => allowed.metrics.includes(metric)),
    filters: draft.filters.map((filter) => formatFilter({ ...filter, value: filter.value.trim() })),
    range: draft.preset === "custom" ? { preset: "custom", from: draft.from, to: draft.to } : { preset: draft.preset },
    chart: allowed.charts.includes(draft.chart) ? draft.chart : allowed.charts[0],
  };
  if (draft.type === "breakdown") {
    definition.dimension = draft.dimension;
    definition.limit = Math.min(Math.max(Math.round(draft.limit) || DEFAULT_LIMIT, 1), MAX_LIMIT);
  }
  if (draft.type === "timeseries") definition.interval = draft.interval;
  return definition;
}

/** A saved definition in the builder. */
export function toDraft(definition: ReportDefinition): ReportDraft {
  return {
    ...NEW_DRAFT,
    type: definition.type,
    dimension: (FILTER_DIMENSIONS as readonly string[]).includes(definition.dimension ?? "")
      ? (definition.dimension as FilterDimension)
      : NEW_DRAFT.dimension,
    interval: definition.interval ?? "day",
    metrics: [...definition.metrics],
    filters: (definition.filters ?? []).flatMap((text) => {
      const first = text.indexOf(":");
      const second = text.indexOf(":", first + 1);
      if (first < 0 || second < 0) return [];
      return [
        {
          dimension: text.slice(0, first),
          operator: text.slice(first + 1, second),
          value: text.slice(second + 1),
        } as Filter,
      ];
    }),
    preset: definition.range.preset,
    from: definition.range.from ?? "",
    to: definition.range.to ?? "",
    limit: definition.limit ?? DEFAULT_LIMIT,
    chart: definition.chart,
  };
}

/** A metric's value in words: a rate as a percentage, a duration in minutes and seconds, a count as a number. */
export function formatMetric(metric: ReportMetric, value: number | null | undefined): string {
  if (value == null) return "–";
  switch (metric) {
    case "bounce_rate":
      return `${formatNumber(Math.round(value * 1000) / 10)}%`;
    case "visit_duration": {
      const minutes = Math.floor(value / 60);
      const seconds = Math.round(value % 60);
      return minutes ? `${minutes}m ${seconds}s` : `${seconds}s`;
    }
    case "views_per_visit":
    case "average_daily_visitors":
      return formatNumber(Math.round(value * 100) / 100);
    default:
      return formatNumber(value);
  }
}

/** The numbers of one metric in an aggregate result. */
function aggregateValue(results: Schemas["AggregateResults"], metric: ReportMetric): number | null | undefined {
  const entry = (results as Record<string, { value?: number | null } | undefined>)[metric];
  return entry?.value;
}

export interface ResultTable {
  /** The header of each column: what the rows are (a metric, date or value), then the metrics. */
  columns: string[];
  rows: { key: string; cells: string[] }[];
  /** The raw numbers per metric and row, for charts: one entry per row. */
  points: { label: string; values: Record<string, number> }[];
  metrics: ReportMetric[];
}

/**
 * A report's numbers as a table, whichever result the answer has: the metrics as rows for totals, a row per day or
 * hour for a time series, a row per value for a breakdown. Only the definition's metrics are shown.
 */
export function resultTable(results: ReportResults, metrics: readonly ReportMetric[]): ResultTable | null {
  if (results.aggregate) {
    const aggregate = results.aggregate.results;
    const shown = metrics.filter((metric) => aggregate && metric in aggregate);
    return {
      columns: [t("customReports.column.metric"), t("customReports.column.value")],
      rows: shown.map((metric) => ({
        key: metric,
        cells: [t(metricLabelKeys[metric]), formatMetric(metric, aggregateValue(aggregate, metric))],
      })),
      points: shown.map((metric) => ({
        label: t(metricLabelKeys[metric]),
        values: { [metric]: aggregateValue(aggregate, metric) ?? 0 },
      })),
      metrics: shown,
    };
  }
  if (results.timeseries) {
    const hourly = results.timeseries.interval === "hour";
    const shown = metrics.filter((metric) => ALLOWED.timeseries.metrics.includes(metric));
    const points = results.timeseries.points.map((point) => {
      const label = hourly ? `${point.start.slice(0, 10)} ${point.start.slice(11, 16)}` : point.start.slice(0, 10);
      const values = Object.fromEntries(
        shown.map((metric) => [metric, (point as unknown as Record<string, number | null | undefined>)[metric] ?? 0]),
      );
      return { label, values, raw: point as unknown as Record<string, number | null | undefined> };
    });
    return {
      columns: [t(hourly ? "customReports.column.hour" : "customReports.column.date"), ...shown.map((m) => t(metricLabelKeys[m]))],
      rows: points.map((point) => ({
        key: point.label,
        cells: [point.label, ...shown.map((metric) => formatMetric(metric, point.raw[metric]))],
      })),
      points: points.map(({ label, values }) => ({ label, values })),
      metrics: shown,
    };
  }
  if (results.breakdown) {
    const shown = metrics.filter((metric) => ALLOWED.breakdown.metrics.includes(metric));
    const rows = results.breakdown.rows.map((row, index) => {
      const label = row.value ?? t("customReports.none");
      const values: Record<string, number> = { visitors: row.visitors, pageviews: row.pageviews };
      return { key: `${index}:${label}`, label, values };
    });
    return {
      columns: [t(dimensionLabelKeys[results.breakdown.dimension]), ...shown.map((m) => t(metricLabelKeys[m]))],
      rows: rows.map((row) => ({
        key: row.key,
        cells: [row.label, ...shown.map((metric) => formatMetric(metric, row.values[metric]))],
      })),
      points: rows.map(({ label, values }) => ({ label, values })),
      metrics: shown,
    };
  }
  return null;
}
