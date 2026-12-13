import type { PageShare, TrafficPoint } from "@/lib/data/types";

/**
 * Mock analytics data still used by the Reports page and by the in-memory mock data source.
 * TODO(P2, reports): move Reports to src/lib/data once the stats API covers it.
 */

export const visitorSeries = [
  5200, 6800, 7600, 7900, 7400, 7000, 7200, 8800, 10900, 12400, 11800, 10400,
  9800, 9600, 10900, 13600, 15600, 15300, 14700, 15800, 15400, 17900, 21800,
  23600, 23900, 24800, 27600, 31200, 34284, 32600, 27500,
];
export const pageviewSeries = [
  9400, 11200, 12100, 11300, 10800, 11900, 13400, 16300, 18200, 17900, 16100,
  15600, 15800, 17200, 20400, 23100, 23600, 22400, 23800, 23300, 24100, 27800,
  29900, 30200, 31100, 32400, 34600, 37100, 38300, 36400, 32800,
];

export const traffic: TrafficPoint[] = visitorSeries.map((visitors, i) => ({
  date: `2026-12-${String(i + 1).padStart(2, "0")}`,
  visitors,
  pageviews: pageviewSeries[i],
}));

export const topPages: PageShare[] = [
  { path: "/", share: 34.2 },
  { path: "/docs", share: 21.1 },
  { path: "/pricing", share: 16.7 },
  { path: "/blog", share: 14.6 },
  { path: "/about", share: 13.4 },
];
