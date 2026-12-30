import type { GlossaryId } from "@/lib/glossary";
import type { MessageKey } from "@/lib/messages";

/**
 * Props shapes of the components. The data functions in this folder build them from contract
 * types (`Schemas` from @openmetrics/api-client) with the mappers in ./mappers.ts, so components
 * never depend on the API's shapes.
 */

export type StatTone = "violet" | "blue" | "green" | "orange" | "cyan" | "pink";

export interface StatMetric {
  id:
    | "visitors"
    | "visits"
    | "pageviews"
    | "bounceRate"
    | "avgDailyVisitors"
    | "customEvents"
    | "conversions"
    | "visitDuration"
    | "viewsPerVisit";
  labelKey: MessageKey;
  /** The card's glossary entry, shown in its info popover (docs/metrics.md). */
  glossary: GlossaryId;
  /** The value; a percentage for `format: "percent"`; null when it has none (bounce rate without visits). */
  value: number | null;
  /** How the value is shown: a count or average, a percentage, or seconds as a duration ("2m 34s"). */
  format: "number" | "percent" | "duration";
  /** Whether a fall is good news, as for bounce rate: the change is then coloured the other way round. */
  lowerIsBetter: boolean;
  /** Change against the comparison, in `changeUnit`; null without a comparison. */
  change: number | null;
  /** A relative change in percent, or for a rate (bounce rate) the difference in percentage points. */
  changeUnit: ChangeUnit;
  /** What the change compares with, for example "the previous period"; null without a comparison. */
  comparedWith: string | null;
  tone: StatTone;
  /** The metric per day over the range, for the sparkline; empty for a metric without a timeseries. */
  trend: number[];
}

export interface TrafficPoint {
  /** Local date in the site's timezone, YYYY-MM-DD. */
  date: string;
  /** Local start time of the hour, HH:mm, for hourly points; absent for daily ones. */
  time?: string;
  visitors: number;
  pageviews: number;
  /** The comparison's point at the same position, if there is a comparison and it has one. */
  previous?: { date: string; time?: string; visitors: number; pageviews: number };
}

export interface CountryShare {
  /** ISO 3166-1 alpha-2 code, as the stats API has it. Null for "Others". */
  code: string | null;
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

/** A breakdown value (a browser, an operating system) and its share of visitors; null for unknown. */
export interface ValueShare {
  value: string | null;
  share: number;
}

/** A breakdown value with its counts over the range and its share of the visitors of all returned values; null for none. */
export interface BreakdownShare {
  /** The value as the stats API has it, which a filter on it uses. */
  value: string | null;
  /** The value as shown, where it differs from `value` (a country code spelled out). */
  label?: string;
  visitors: number;
  pageviews: number;
  /** For a breakdown of visits: the visits that started with the value; the share is then of the visits. */
  visits?: number;
  share: number;
}

/** The dimensions of Reports → Acquisition. */
export const ACQUISITION_DIMENSIONS = ["channel", "source", "medium", "campaign", "term", "content"] as const;

export type AcquisitionDimension = (typeof ACQUISITION_DIMENSIONS)[number];

/** Reports → Acquisition: where visitors came from, by channel, source and UTM parameter. */
export interface AcquisitionData {
  /** The resolved range; null without data (no site, or no stats API). */
  range: DashboardRange | null;
  /** Pageviews grouped by their own channel and source, or visits by their first event's. */
  count: "pageviews" | "visits";
  breakdowns: Record<AcquisitionDimension, BreakdownShare[]>;
}

/** The dimensions of Reports → Locations. */
export const LOCATION_DIMENSIONS = ["country", "region", "city"] as const;

export type LocationDimension = (typeof LOCATION_DIMENSIONS)[number];

/**
 * Reports → Locations: visitors by country, region and city. Values are those of the stats API ("Bavaria, DE"), and
 * labels the place names with the country spelled out ("Bavaria, Germany"); null for an unknown location.
 */
export interface LocationData {
  /** The resolved range; null without data (no site, or no stats API). */
  range: DashboardRange | null;
  breakdowns: Record<LocationDimension, BreakdownShare[]>;
  /** The dimensions the site no longer stores, by its location precision (region, city); empty without data. */
  notCollected: LocationDimension[];
}

/** The orders of the pages on Reports → Engagement. */
export const PAGE_SORTS = ["entries", "exits", "pageviews"] as const;

export type PageSort = (typeof PAGE_SORTS)[number];

/** A page of the visits in the range, with its entries, exits and time on page. */
export interface PageStats {
  page: string;
  entries: number;
  /** Share of the entries that bounced, in percent; null without entries. */
  bounceRate: number | null;
  exits: number;
  pageviews: number;
  /** Average seconds to the next pageview of the visit; null if no pageview has one. */
  timeOnPage: number | null;
  /** Average deepest scroll depth of the visits on the page, in percent; null without scroll data. */
  scrollDepth: number | null;
}

/** How a change is given: relative, in percent, or for a rate as the difference in percentage points. */
export type ChangeUnit = "percent" | "points";

/** A value over the range and its change against the period of the same length before it. */
export interface PeriodValue {
  /** Null without a basis, such as visits. */
  value: number | null;
  /** Null when either period has no value. */
  change: number | null;
  /** The unit of `change`: percentage points for a rate (bounce rate), percent otherwise. */
  changeUnit: ChangeUnit;
}

/** Reports → Engagement: how visits went, and their pages. */
export interface EngagementData {
  /** The resolved range; null without data (no site, or no stats API). */
  range: DashboardRange | null;
  /** In seconds. */
  visitDuration: PeriodValue;
  /** In percent. */
  bounceRate: PeriodValue;
  viewsPerVisit: PeriodValue;
  pages: Record<PageSort, PageStats[]>;
}

/** A custom event name with its counts over the range. */
export interface EventCount {
  name: string;
  customEvents: number;
  visitors: number;
  /** Share of all custom events of the listed names, in percent. */
  share: number;
}

/** Custom events per day or hour, for the Events trend. */
export interface EventPoint {
  /** Local date, YYYY-MM-DD; for hourly points the local date and hour, YYYY-MM-DDTHH:mm. */
  date: string;
  customEvents: number;
  /** The comparison's custom events at the same position, if there is a comparison and it has a point there. */
  previousCustomEvents?: number;
}

/** A site in the site picker: its ID (the `site` URL parameter) and the name shown. */
export interface SiteOption {
  id: string;
  /** The first hostname, or the name for a site without one. */
  label: string;
  /** The names of the site's environments, sorted; production is one of them. */
  environments: string[];
}

export interface Website extends SiteOption {
  name: string;
  /** YYYY-MM-DD. */
  addedOn: string;
  /** Whether accepted events arrive (the API's installation status), or `unknown` when it could not be read. */
  installation: "waiting_for_events" | "receiving" | "no_recent_events" | "unknown";
  /** Billable events this month in the days the ledger has closed, or null when the usage could not be read. */
  eventsThisMonth: number | null;
}

export interface CurrentUser {
  /** First name, for greetings. */
  name: string;
  fullName: string;
  email: string;
  initial: string;
  /** The profile picture at the identity provider, shown instead of the initial; absent when there is none. */
  picture?: string;
}

/** The signed-in user on the Settings page (`GET /api/v1/me`). */
export interface AccountProfile extends CurrentUser {
  /** The identity provider's page for password, passkeys and two-factor authentication. */
  accountManagementUrl: string;
}

/** The terms of service and the website's legal pages, for the acceptance page and Settings. */
export interface Legal {
  /** The version to accept and when the user accepted it; null when the service requires no terms. */
  terms: { version: string; acceptedAt: string | null } | null;
  links: { terms: string; privacy: string; dpa: string; subprocessors: string };
}

export interface UsageMonth {
  /** First day of the month, YYYY-MM-01. */
  month: string;
  events: number;
}

export interface UsageSummary {
  /** Billable events in the current month so far, in the days the ledger has closed. */
  eventsUsed: number;
  /** The last UTC day the ledger has closed (YYYY-MM-DD), or null if none of the range is closed yet. */
  countedThrough: string | null;
  /** Billable events per month, oldest first. */
  history: UsageMonth[];
  /** The billing period that includes today, or null without an organization. */
  period: UsagePeriodSummary | null;
}

/** A billing period (a calendar month in UTC) with the plan's allowances, as Billing & Usage shows it. */
export interface UsagePeriodSummary {
  /** First and last UTC day (YYYY-MM-DD), both included. */
  startsOn: string;
  endsOn: string;
  /** The plan in force today. */
  planName: string;
  /** Billable events in production, and in every other environment, on the closed days. */
  productionEvents: number;
  nonProductionEvents: number;
  /** What the plan includes for the period; null for no limit. */
  productionAllowance: number | null;
  nonProductionAllowance: number | null;
  /** Production events at the current daily average, or null before the first day is closed. */
  productionForecast: number | null;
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
  /** The resolved comparison; null without one. */
  comparison: DashboardRange | null;
  stats: StatMetric[];
  traffic: TrafficPoint[];
  countries: CountryShare[];
  topPages: PageShare[];
  devices: DeviceShare[];
  browsers: ValueShare[];
  operatingSystems: ValueShare[];
}

/** Reports → Overview: the main numbers of the range with their changes, and the traffic chart. */
export interface OverviewData {
  /** The resolved range; null without data (no site, or no stats API). */
  range: DashboardRange | null;
  /** Visitors, Visits, Pageviews and Bounce rate, as the dashboard's cards. */
  stats: StatMetric[];
  traffic: TrafficPoint[];
}

export interface EventsData {
  /** The resolved range; null without data (no site, or no stats API). */
  range: DashboardRange | null;
  /** Custom events over the range. */
  total: number;
  /** Change of `total` against the comparison, in percent; null without a comparison. */
  change: number | null;
  /** What the change compares with; null without a comparison. */
  comparedWith: string | null;
  /** Event names by custom events, the most first. */
  names: EventCount[];
  /** Whether the API has more names than `names` holds. */
  moreNames: boolean;
  trend: EventPoint[];
}

/** A saved filter combination of the site (contracts/openapi.yaml, Segments tag). */
/** The live page: what happened on the site in the last minutes (`stats/live`). */
export interface LiveData {
  /** Distinct visitors in the last 5 minutes. */
  visitorsNow: number;
  /** When the numbers were read (RFC 3339, UTC). */
  asOf: string;
  /** The last 30 minutes, oldest first; `minute` is the start (RFC 3339, UTC). */
  minutes: { minute: string; pageviews: number; visitors: number }[];
  pages: { page: string; visitors: number; pageviews: number }[];
  /** `source` is null for direct traffic. */
  sources: { source: string | null; visitors: number }[];
}

/** A note on one day of the site's charts (contracts/openapi.yaml, Annotations tag). */
export interface ChartAnnotation {
  id: string;
  /** The day, a local date (YYYY-MM-DD) in the site's timezone. */
  date: string;
  text: string;
  /** Whether the signed-in user may change and delete it. */
  editable: boolean;
}

export interface SavedSegment {
  id: string;
  name: string;
  /** The filters the web app can apply, as `filter` parameters; never empty. */
  filters: string[];
  /** Whether the signed-in user may delete it. */
  deletable: boolean;
}

/** What completes a goal (contracts/openapi.yaml, Goals tag). */
export type GoalType = "pageview" | "event" | "revenue";

/** Whether a goal's conversions are visits or visitors. */
export type GoalCountBy = "visits" | "visitors";

/** A goal with its conversions in the range. */
export interface GoalRow {
  id: string;
  name: string;
  type: GoalType;
  /** The page of a pageview goal, `*` for any characters; null for the other types. */
  path: string | null;
  /** The custom event of an event or revenue goal; null for a pageview goal. */
  eventName: string | null;
  countBy: GoalCountBy;
  /** Visits (or visitors) that completed the goal. */
  conversions: number;
  /** All visits (or visitors) in the range. */
  total: number;
  /** Conversion rate in percent with one decimal; null without visits. */
  rate: number | null;
  /** Change of the conversions against the comparison, in percent; null without a comparison or from 0. */
  change: number | null;
  /** For a revenue goal, the gross revenue of the events that completed it, in the reporting currency; else null. */
  revenue: string | null;
  /** Change of the revenue against the comparison, in percent; null without a comparison, revenue or from 0. */
  revenueChange: number | null;
}

/** The Goals page and Reports → Conversions for one site and range. */
export interface GoalsData {
  /** The resolved range; null without data (no site, or no goals API). */
  range: DashboardRange | null;
  goals: GoalRow[];
  /** What the changes compare with, for labels; null without a comparison. */
  comparedWith: string | null;
  /** The site's reporting currency, of the goals' revenue; null without data. */
  currency: string | null;
}

/** Gross, refunds and net as decimal strings, as the stats API sends them (contracts/openapi.yaml, `Amount`). */
export interface RevenueAmounts {
  gross: string;
  refunds: string;
  net: string;
}

/** The revenue of one original currency in the range. */
export interface RevenueCurrencyRow extends RevenueAmounts {
  currency: string;
  revenueEvents: number;
  refundEvents: number;
  /** Events left out of the converted amounts: no reference rate of the currency for their date. */
  unconvertedEvents: number;
}

/** Reports → Conversions, Revenue (`stats/revenue`). */
export interface RevenueData {
  /** The reporting currency (ISO 4217); null without data. */
  currency: string | null;
  total: RevenueAmounts;
  revenueEvents: number;
  refundEvents: number;
  /** The dates of the ECB reference rates used; null when no amount needed converting. */
  rates: { from: string; to: string } | null;
  currencies: RevenueCurrencyRow[];
  /** Each local date of the range, in the reporting currency. */
  days: ({ date: string } & RevenueAmounts)[];
  /** Change of each total against the comparison, in percent; null each without a comparison or from 0. */
  change: Record<keyof RevenueAmounts, number | null>;
  /** What the changes compare with, for labels; null without a comparison. */
  comparedWith: string | null;
}

/** What completes a funnel step (contracts/openapi.yaml, Funnels tag). */
export type FunnelStepType = "pageview" | "event";

/** A step of a funnel: a page (`path`, `*` for any characters) or a custom event name. */
export interface FunnelStepDef {
  type: FunnelStepType;
  path: string | null;
  eventName: string | null;
}

export interface FunnelDef {
  id: string;
  name: string;
  steps: FunnelStepDef[];
}

/** A step of a funnel with its visits in the range. */
export interface FunnelStepResult extends FunnelStepDef {
  visits: number;
  /** Share of the first step's visits, in percent with one decimal; null when the first step has none. */
  conversionRate: number | null;
  /** Visits of the step before that did not reach this one; 0 for the first step. */
  dropOff: number;
  /** Drop-off as a share of the step before, in percent; null for the first step and when the step before has none. */
  dropOffRate: number | null;
}

/** The Funnels page for one site and range: the funnels, and the steps of the selected one. */
export interface FunnelsData {
  /** The resolved range; null without data (no site, no funnels, or no funnels API). */
  range: DashboardRange | null;
  funnels: FunnelDef[];
  /** The funnel the URL selects, or the first; null without funnels. */
  selected: { funnel: FunnelDef; steps: FunnelStepResult[] } | null;
}

/** An event as the Event Explorer shows it (contracts/openapi.yaml, `ExplorerEvent`). Empty strings mean "none". */
export interface ExplorerEvent {
  id: string;
  name: string;
  environment: string;
  /** When the event happened, as sent or as received. */
  timestamp: string;
  receivedAt: string;
  page: { hostname: string; path: string };
  referrer: { hostname: string; path: string };
  channel: string;
  utm: { source: string; medium: string; campaign: string; term: string; content: string };
  country: string;
  region: string;
  city: string;
  browser: string;
  browserVersion: string;
  os: string;
  osVersion: string;
  deviceType: string;
  isBot: boolean;
  /** The properties as stored, nested objects as dotted paths. */
  properties: Record<string, unknown>;
  revenue: { amount: string; currency: string } | null;
  /** The schema version the event was checked against; null without a schema. */
  schemaVersion: number | null;
  validationStatus: "unvalidated" | "valid" | "warned";
}

/** One page of Explorer events and the cursor of the next, null on the last. */
export interface ExplorerEventPage {
  events: ExplorerEvent[];
  nextCursor: string | null;
}

/** A rejected or warned event (contracts/openapi.yaml, `Diagnostic`). */
export interface RejectedEvent {
  id: string;
  receivedAt: string;
  outcome: "rejected" | "warned";
  /** The reason code of the tracking response. */
  code: string;
  eventName: string | null;
  pointer: string | null;
  detail: string | null;
  /** The event as sent, cut to 1,024 characters, so possibly not valid JSON. */
  payload: string;
}

/** One page of rejected and warned events and the cursor of the next, null on the last. */
export interface RejectedEventPage {
  events: RejectedEvent[];
  nextCursor: string | null;
}

/** A property's type in an event schema (contracts/openapi.yaml, `PropertyType`). */
export type PropertyType = "string" | "integer" | "decimal" | "boolean" | "string[]" | "integer[]" | "decimal[]" | "boolean[]";

/** A property of an event schema version. */
export interface SchemaProperty {
  path: string;
  type: PropertyType;
  required: boolean;
  /** The values it may have; null for any value of its type. */
  allowedValues: (string | number)[] | null;
  description: string | null;
}

/** One version of an event schema (contracts/openapi.yaml, `EventSchema`). */
export interface EventSchemaVersion {
  eventName: string;
  version: number;
  description: string | null;
  properties: SchemaProperty[];
  createdAt: string;
}

/** An event name the site sent (contracts/openapi.yaml, `ObservedEventSummary`). */
export interface ObservedEventName {
  eventName: string;
  firstSeenAt: string;
  lastSeenAt: string;
  propertyCount: number;
}

/** A property path seen with an event name, with the types of its values (`null` included). */
export interface ObservedProperty {
  path: string;
  types: string[];
  lastSeenAt: string;
}

/** An environment and how its events are checked against the schemas. */
export interface EnvironmentValidation {
  name: string;
  validationMode: "off" | "warn" | "enforce";
}

/** Events of a range by outcome: distinct stored (bots left out), warned, rejected, and further stored copies. */
export interface QualityCounts {
  stored: number;
  warned: number;
  rejected: number;
  duplicates: number;
}

/** One event name's counts; `eventName` is null for rejected events whose name was not a string. */
export interface QualityEvent extends QualityCounts {
  eventName: string | null;
}

/** The diagnostics of one outcome and reason code. */
export interface QualityCode {
  outcome: "rejected" | "warned";
  code: string;
  count: number;
}

/** A closed UTC day as the usage ledger's metering job counted it. */
export interface QualityDay {
  day: string;
  billable: number;
  duplicates: number;
  rejected: number;
}

/** What the data-quality view shows for one environment and range (`getDataQuality`). */
/** A local date on which an environment stored far more events than normal (`listTrafficSpikes`). */
export interface TrafficSpike {
  /** The local date (the site's timezone). */
  date: string;
  events: number;
  expected: number;
  /** `events / expected`, rounded to one decimal. */
  ratio: number;
  /** The local hour with the most events, 0 to 23. */
  peakHour: number;
  peakHourEvents: number;
}

export interface DataQuality {
  from: string;
  to: string;
  totals: QualityCounts;
  events: QualityEvent[];
  codes: QualityCode[];
  days: QualityDay[];
}
