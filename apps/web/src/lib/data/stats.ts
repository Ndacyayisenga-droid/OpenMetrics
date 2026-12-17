import { ApiError } from "@openmetrics/api-client";
import { shiftDate } from "@/lib/data/dates";
import {
  percentChange,
  toCountryShares,
  toDeviceShares,
  toEventCounts,
  toEventPoints,
  toPageShares,
  toStatMetrics,
  toTrafficPoints,
  toValueShares,
} from "@/lib/data/mappers";
import { isMissingEndpoint } from "@/lib/data/missing-endpoint";
import { getDataSource } from "@/lib/data/source";
import type { DashboardData, EventsData } from "@/lib/data/types";
import { DEFAULT_RANGE, isSingleDay, type RangeQuery } from "@/lib/search-params";

/** Number of rows fetched for the breakdown cards; shares are computed over these rows. */
const BREAKDOWN_ROWS = 100;

/**
 * Everything the dashboard shows for one site and range. The trend is by the hour for a range of one day, by day
 * otherwise.
 *
 * The cards' change values compare the range with the period of the same length just before it.
 * TODO(P2, comparisons): use the comparison support of the stats API once it exists.
 */
export async function getDashboardData(
  siteId: string,
  range: RangeQuery = { range: DEFAULT_RANGE },
): Promise<DashboardData> {
  const source = await getDataSource();
  let results;
  try {
    results = await Promise.all([
      source.getAggregate(siteId, range),
      source.getTimeseries(siteId, { ...range, interval: isSingleDay(range) ? "hour" : "day" }),
      source.getBreakdown(siteId, { ...range, dimension: "country", limit: BREAKDOWN_ROWS }),
      source.getBreakdown(siteId, { ...range, dimension: "page", limit: BREAKDOWN_ROWS }),
      source.getBreakdown(siteId, { ...range, dimension: "device", limit: BREAKDOWN_ROWS }),
      source.getBreakdown(siteId, { ...range, dimension: "browser", limit: BREAKDOWN_ROWS }),
      source.getBreakdown(siteId, { ...range, dimension: "os", limit: BREAKDOWN_ROWS }),
    ]);
  } catch (error) {
    if (isMissingEndpoint(error)) return emptyDashboard;
    throw error;
  }
  const [current, series, countries, pages, devices, browsers, operatingSystems] = results;
  const { from, to, timezone } = current.range;
  const previous = await previousAggregate(siteId, current.range);

  return {
    range: { from, to, timezone },
    stats: toStatMetrics(current, previous, series),
    traffic: toTrafficPoints(series),
    countries: toCountryShares(countries),
    topPages: toPageShares(pages),
    devices: toDeviceShares(devices),
    browsers: toValueShares(browsers),
    operatingSystems: toValueShares(operatingSystems),
  };
}

/**
 * The aggregate of the period of the same length just before `range`, or null when it cannot be read: it can lie
 * before the retention limit, and then there is no change value.
 */
async function previousAggregate(siteId: string, { from, days }: { from: string; days: number }) {
  const source = await getDataSource();
  return source
    .getAggregate(siteId, { range: "custom", from: shiftDate(from, -days), to: shiftDate(from, -1) })
    .catch(() => null);
}

/** The dashboard with no data: for an organization without sites, and while the backend has no stats API. */
export const emptyDashboard: DashboardData = {
  range: null,
  stats: [],
  traffic: [],
  countries: [],
  topPages: [],
  devices: [],
  browsers: [],
  operatingSystems: [],
};

/**
 * The dashboard for the site and the URL's range: empty without a site, and null for a range the stats API refuses
 * (`validation_failed`). The URL can hold any dates; only the API knows the site's today and the retention limit.
 */
export async function getDashboardForRange(
  siteId: string | undefined,
  range: RangeQuery,
): Promise<DashboardData | null> {
  if (!siteId) return emptyDashboard;
  return refusedAsNull(() => getDashboardData(siteId, range));
}

/** The result of `load`, or null when the stats API refuses the range (`validation_failed`). */
async function refusedAsNull<T>(load: () => Promise<T>): Promise<T | null> {
  try {
    return await load();
  } catch (error) {
    if (error instanceof ApiError && error.code === "validation_failed") return null;
    throw error;
  }
}

/** The Events page with no data: for an organization without sites, and while the backend has no stats API. */
export const emptyEvents: EventsData = { range: null, total: 0, change: 0, names: [], moreNames: false, trend: [] };

/**
 * The Events page's counts for one site and range: custom events in total and per day (by the hour for one day), and
 * the first page of event names. Property analysis comes in Phase 3 (Event Explorer).
 */
export async function getEventsData(siteId: string, range: RangeQuery = { range: DEFAULT_RANGE }): Promise<EventsData> {
  const source = await getDataSource();
  let results;
  try {
    results = await Promise.all([
      source.getAggregate(siteId, { ...range, metrics: ["custom_events"] }),
      source.getTimeseries(siteId, { ...range, interval: isSingleDay(range) ? "hour" : "day", metrics: ["custom_events"] }),
      source.getEvents(siteId, { ...range, limit: BREAKDOWN_ROWS }),
    ]);
  } catch (error) {
    if (isMissingEndpoint(error)) return emptyEvents;
    throw error;
  }
  const [current, series, events] = results;
  const total = current.results.custom_events?.value ?? 0;
  const previous = await previousAggregate(siteId, current.range);
  const { from, to, timezone } = current.range;
  return {
    range: { from, to, timezone },
    total,
    change: percentChange(total, previous?.results.custom_events?.value),
    names: toEventCounts(events),
    moreNames: events.next_cursor !== null,
    trend: toEventPoints(series),
  };
}

/** The Events page for the site and the URL's range: empty without a site, null for a range the API refuses. */
export async function getEventsForRange(siteId: string | undefined, range: RangeQuery): Promise<EventsData | null> {
  if (!siteId) return emptyEvents;
  return refusedAsNull(() => getEventsData(siteId, range));
}

/**
 * Visitors now: distinct visitors in the last five minutes, or null when the number cannot be read. The dashboard
 * still shows everything else then; the next refresh tries again.
 */
export async function getVisitorsNow(siteId: string): Promise<number | null> {
  const source = await getDataSource();
  try {
    return (await source.getRealtime(siteId)).visitors_now;
  } catch {
    return null;
  }
}
