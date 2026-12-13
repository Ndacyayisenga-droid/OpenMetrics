import type { PageShare, TrafficPoint } from "@/lib/data/types";
import { pageviewSeries, visitorSeries } from "@/mocks/seeds";

/**
 * Mock analytics data still used by the Reports page, built from the mock API seeds.
 * TODO(P2, reports): move Reports to src/lib/data once the stats API covers it.
 */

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
