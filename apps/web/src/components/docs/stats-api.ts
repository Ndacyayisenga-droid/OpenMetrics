import type { operationExamples } from "@openmetrics/api-client";

type OperationId = keyof typeof operationExamples;

/**
 * The operations of the public Stats API, the ones contracts/openapi.yaml lets secret API keys with `stats:read` call,
 * in the order the reference lists them. stats-api.test.ts checks them against the contract.
 */
export const STATS_OPERATIONS = [
  { id: "getStatsAggregate", path: "/api/v1/sites/{site_id}/stats/aggregate", description: "Totals for a range: visitors, pageviews, visits, bounce rate and more" },
  { id: "getStatsTimeseries", path: "/api/v1/sites/{site_id}/stats/timeseries", description: "Metrics per hour, day, week or month" },
  { id: "getStatsBreakdown", path: "/api/v1/sites/{site_id}/stats/breakdown", description: "Top pages, sources, countries, devices and more" },
  { id: "getStatsEvents", path: "/api/v1/sites/{site_id}/stats/events", description: "Custom events with their counts and properties" },
  { id: "getStatsPages", path: "/api/v1/sites/{site_id}/stats/pages", description: "Pages with entries, exits and time on page" },
  { id: "getStatsConversions", path: "/api/v1/sites/{site_id}/stats/conversions", description: "Conversions of the site's goals" },
  { id: "getStatsFunnel", path: "/api/v1/sites/{site_id}/stats/funnels/{funnel_id}", description: "A funnel's visitors per step" },
  { id: "getReportResults", path: "/api/v1/sites/{site_id}/stats/reports/{report_id}", description: "A saved custom report's numbers" },
  { id: "getStatsRevenue", path: "/api/v1/sites/{site_id}/stats/revenue", description: "Revenue in the reporting currency" },
  { id: "getStatsRealtime", path: "/api/v1/sites/{site_id}/stats/realtime", description: "Visitors in the last 5 minutes" },
  { id: "getStatsLive", path: "/api/v1/sites/{site_id}/stats/live", description: "The last 30 minutes, minute by minute" },
] as const satisfies readonly { id: OperationId; path: string; description: string }[];
