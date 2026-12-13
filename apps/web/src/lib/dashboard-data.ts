import type { MessageKey } from "@/lib/messages";

/** Mock analytics data. Replace with API calls once a backend exists. */

export type StatTone = "violet" | "blue" | "green" | "orange";

export interface StatMetric {
  id: string;
  labelKey: MessageKey;
  /** Short glossary definition shown in the card's info popover (docs/metrics.md). */
  definitionKey: MessageKey;
  value: number;
  change: number;
  tone: StatTone;
  trend: number[];
}

export const stats: StatMetric[] = [
  {
    id: "visitors",
    labelKey: "stats.visitors",
    definitionKey: "stats.visitors.definition",
    value: 48750,
    change: 12.5,
    tone: "violet",
    trend: [12, 14, 11, 13, 15, 12, 14, 17, 15, 16, 14, 18, 16, 19, 17, 21, 19, 24],
  },
  {
    id: "avgDailyVisitors",
    labelKey: "stats.avgDailyVisitors",
    definitionKey: "stats.avgDailyVisitors.definition",
    value: 1625,
    change: 14.3,
    tone: "blue",
    trend: [10, 12, 10, 11, 13, 11, 12, 14, 13, 15, 13, 16, 14, 17, 15, 18, 17, 21],
  },
  {
    id: "pageviews",
    labelKey: "stats.pageviews",
    definitionKey: "stats.pageviews.definition",
    value: 142320,
    change: 16.8,
    tone: "green",
    trend: [14, 13, 15, 14, 16, 15, 14, 16, 18, 16, 17, 19, 17, 20, 18, 21, 23, 20],
  },
  {
    id: "customEvents",
    labelKey: "stats.customEvents",
    definitionKey: "stats.customEvents.definition",
    value: 4892,
    change: 20.1,
    tone: "orange",
    trend: [11, 13, 12, 14, 13, 15, 14, 13, 16, 15, 17, 16, 18, 17, 19, 21, 23, 19],
  },
];

export interface TrafficPoint {
  date: string;
  visitors: number;
  pageviews: number;
}

const visitorSeries = [
  5200, 6800, 7600, 7900, 7400, 7000, 7200, 8800, 10900, 12400, 11800, 10400,
  9800, 9600, 10900, 13600, 15600, 15300, 14700, 15800, 15400, 17900, 21800,
  23600, 23900, 24800, 27600, 31200, 34284, 32600, 27500,
];
const pageviewSeries = [
  9400, 11200, 12100, 11300, 10800, 11900, 13400, 16300, 18200, 17900, 16100,
  15600, 15800, 17200, 20400, 23100, 23600, 22400, 23800, 23300, 24100, 27800,
  29900, 30200, 31100, 32400, 34600, 37100, 38300, 36400, 32800,
];

export const traffic: TrafficPoint[] = visitorSeries.map((visitors, i) => ({
  date: `2026-12-${String(i + 1).padStart(2, "0")}`,
  visitors,
  pageviews: pageviewSeries[i],
}));

export interface CountryShare {
  /** ISO 3166-1 numeric code, matching world-atlas ids. Null for "Others". */
  isoNumeric: string | null;
  name: string;
  share: number;
}

export const countries: CountryShare[] = [
  { isoNumeric: "840", name: "United States", share: 32.4 },
  { isoNumeric: "276", name: "Germany", share: 18.7 },
  { isoNumeric: "826", name: "United Kingdom", share: 12.1 },
  { isoNumeric: "124", name: "Canada", share: 8.9 },
  { isoNumeric: null, name: "Others", share: 27.9 },
];

export interface PageShare {
  path: string;
  share: number;
}

export const topPages: PageShare[] = [
  { path: "/", share: 34.2 },
  { path: "/docs", share: 21.1 },
  { path: "/pricing", share: 16.7 },
  { path: "/blog", share: 14.6 },
  { path: "/about", share: 13.4 },
];

export interface DeviceShare {
  key: "desktop" | "mobile" | "tablet";
  labelKey: MessageKey;
  share: number;
}

export const devices: DeviceShare[] = [
  { key: "desktop", labelKey: "devices.desktop", share: 62.3 },
  { key: "mobile", labelKey: "devices.mobile", share: 34.1 },
  { key: "tablet", labelKey: "devices.tablet", share: 3.6 },
];

export type EventKind = "conversion" | "pageview" | "custom";

export interface RecentEvent {
  id: string;
  name: string;
  kind: EventKind;
  minutesAgo: number;
}

export const recentEvents: RecentEvent[] = [
  { id: "e1", name: "signup", kind: "conversion", minutesAgo: 2 },
  { id: "e2", name: "page_view", kind: "pageview", minutesAgo: 3 },
  { id: "e3", name: "custom_event", kind: "custom", minutesAgo: 5 },
  { id: "e4", name: "purchase", kind: "conversion", minutesAgo: 7 },
  { id: "e5", name: "page_view", kind: "pageview", minutesAgo: 8 },
];

export const currentUser = { name: "Noah", initial: "N" };

export const plan = { daysLeft: 12 };
