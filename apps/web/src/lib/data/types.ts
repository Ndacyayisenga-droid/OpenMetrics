import type { MessageKey } from "@/lib/messages";

/**
 * Props shapes of the components. The data functions in this folder build them from contract
 * types (`Schemas` from @openmetrics/api-client) with the mappers in ./mappers.ts, so components
 * never depend on the API's shapes.
 */

export type StatTone = "violet" | "blue" | "green" | "orange";

export interface StatMetric {
  id: "visitors" | "avgDailyVisitors" | "pageviews" | "customEvents";
  labelKey: MessageKey;
  /** Short glossary definition shown in the card's info popover (docs/metrics.md). */
  definitionKey: MessageKey;
  value: number;
  /** Change against the previous period of the same length, in percent. */
  change: number;
  tone: StatTone;
  /** The metric per day over the range, for the sparkline. */
  trend: number[];
}

export interface TrafficPoint {
  /** Local date in the site's timezone, YYYY-MM-DD. */
  date: string;
  visitors: number;
  pageviews: number;
}

export interface CountryShare {
  /** ISO 3166-1 numeric code, matching world-atlas ids. Null for "Others". */
  isoNumeric: string | null;
  name: string;
  share: number;
}

export interface PageShare {
  path: string;
  share: number;
}

export interface DeviceShare {
  key: "desktop" | "mobile" | "tablet";
  labelKey: MessageKey;
  share: number;
}

export type EventKind = "conversion" | "pageview" | "custom";

export interface RecentEvent {
  id: string;
  name: string;
  kind: EventKind;
  minutesAgo: number;
}

export interface Website {
  domain: string;
  /** YYYY-MM-DD. */
  addedOn: string;
  /** Billable events this month. */
  events: number;
  /** Events were accepted in the last 24 hours. */
  active: boolean;
}

export interface CurrentUser {
  /** First name, for greetings. */
  name: string;
  fullName: string;
  email: string;
  initial: string;
}

export interface UsageMonth {
  /** First day of the month, YYYY-MM-01. */
  month: string;
  events: number;
}

export interface UsageSummary {
  /** Billable events in the current month so far. */
  eventsUsed: number;
  /** Billable events per month, oldest first. */
  history: UsageMonth[];
}

export interface DashboardData {
  stats: StatMetric[];
  traffic: TrafficPoint[];
  countries: CountryShare[];
  topPages: PageShare[];
  devices: DeviceShare[];
}
