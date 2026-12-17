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
  /** Local start time of the hour, HH:mm, for hourly points; absent for daily ones. */
  time?: string;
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

/** A site in the site picker: its ID (the `site` URL parameter) and the name shown. */
export interface SiteOption {
  id: string;
  /** The first hostname, or the name for a site without one. */
  label: string;
}

export interface Website extends SiteOption {
  name: string;
  /** YYYY-MM-DD. */
  addedOn: string;
  /** Whether accepted events arrive (the API's installation status), or `unknown` when it could not be read. */
  installation: "waiting_for_events" | "receiving" | "no_recent_events" | "unknown";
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

/** The dates a dashboard shows, as the API resolved them. */
export interface DashboardRange {
  /** First local date, YYYY-MM-DD. */
  from: string;
  /** Last local date, YYYY-MM-DD. */
  to: string;
  /** The site's IANA timezone, in which the dates and hours are local. */
  timezone: string;
}

export interface DashboardData {
  /** The resolved range; null without data (no site, or no stats API). */
  range: DashboardRange | null;
  stats: StatMetric[];
  traffic: TrafficPoint[];
  countries: CountryShare[];
  topPages: PageShare[];
  devices: DeviceShare[];
}
