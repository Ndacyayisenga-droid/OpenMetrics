import { ApiError, type Schemas } from "@openmetrics/api-client";
import { dateIn, daysIncluded, shiftDate } from "@/lib/data/dates";
import {
  percentChange,
  toBreakdownShares,
  toCountryShares,
  toDeviceShares,
  toEventCounts,
  toEventPoints,
  toPageShares,
  toPageStats,
  toPlaceShares,
  toStatMetrics,
  toTrafficPoints,
  toValueShares,
} from "@/lib/data/mappers";
import { isMissingEndpoint } from "@/lib/data/missing-endpoint";
import { getDataSource } from "@/lib/data/source";
import {
  ACQUISITION_DIMENSIONS,
  LOCATION_DIMENSIONS,
  PAGE_SORTS,
  type AcquisitionData,
  type BreakdownShare,
  type DashboardData,
  type DashboardRange,
  type EngagementData,
  type EventsData,
  type LocationData,
  type PeriodValue,
} from "@/lib/data/types";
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
  timezone?: string,
): Promise<DashboardData> {
  const source = await getDataSource();
  const previous = previousAggregateEarly(siteId, range, timezone);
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
  const { from, to } = current.range;

  return {
    range: { from, to, timezone: current.range.timezone },
    stats: toStatMetrics(current, await previous(current.range), series),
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
async function previousAggregate(siteId: string, { from, days }: Period, filter: string[] | undefined) {
  const source = await getDataSource();
  return source
    .getAggregate(siteId, { range: "custom", from: shiftDate(from, -days), to: shiftDate(from, -1), ...(filter && { filter }) })
    .catch(() => null);
}

type Period = { from: string; days: number };

/**
 * The previous period's aggregate, requested at once for the dates the stats API is expected to resolve `range` to,
 * so it loads alongside the range's own stats instead of after them. Call the result with the range the API
 * resolved: when it is not the expected one (a site without a known timezone, or midnight passed in between), the
 * previous period is requested again for the resolved dates.
 */
function previousAggregateEarly(siteId: string, range: RangeQuery, timezone: string | undefined) {
  const expected = timezone === undefined ? undefined : expectedPeriod(range, timezone);
  const early = expected && previousAggregate(siteId, expected, range.filter);
  // Not awaited when the range's own stats fail first; the caller sees that failure instead.
  early?.catch(() => {});
  return (resolved: Period) =>
    early && expected.from === resolved.from && expected.days === resolved.days
      ? early
      : previousAggregate(siteId, resolved, range.filter);
}

/**
 * The dates the stats API resolves `range` to on today's date in the site's timezone (StatsRange.resolve in the
 * backend), or undefined for a timezone this runtime does not know.
 */
export function expectedPeriod(range: RangeQuery, timezone: string, now = new Date()): Period | undefined {
  let today;
  try {
    today = dateIn(timezone, now);
  } catch {
    return undefined;
  }
  const period = (from: string, to: string) => ({ from, days: daysIncluded(from, to) });
  const firstOfMonth = `${today.slice(0, 7)}-01`;
  switch (range.range) {
    case "today":
      return period(today, today);
    case "yesterday":
      return period(shiftDate(today, -1), shiftDate(today, -1));
    case "7d":
      return period(shiftDate(today, -6), today);
    case "30d":
      return period(shiftDate(today, -29), today);
    case "90d":
      return period(shiftDate(today, -89), today);
    case "month":
      return period(firstOfMonth, today);
    case "last_month": {
      const last = shiftDate(firstOfMonth, -1);
      return period(`${last.slice(0, 7)}-01`, last);
    }
    case "custom":
      return period(range.from, range.to);
  }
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
  site: { id: string; timezone: string } | undefined,
  range: RangeQuery,
): Promise<DashboardData | null> {
  if (!site) return emptyDashboard;
  return refusedAsNull(() => getDashboardData(site.id, range, site.timezone));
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
export async function getEventsData(
  siteId: string,
  range: RangeQuery = { range: DEFAULT_RANGE },
  timezone?: string,
): Promise<EventsData> {
  const source = await getDataSource();
  const previous = previousAggregateEarly(siteId, range, timezone);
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
  const { from, to } = current.range;
  return {
    range: { from, to, timezone: current.range.timezone },
    total,
    change: percentChange(total, (await previous(current.range))?.results.custom_events?.value),
    names: toEventCounts(events),
    moreNames: events.next_cursor !== null,
    trend: toEventPoints(series),
  };
}

/** The Events page for the site and the URL's range: empty without a site, null for a range the API refuses. */
export async function getEventsForRange(
  site: { id: string; timezone: string } | undefined,
  range: RangeQuery,
): Promise<EventsData | null> {
  if (!site) return emptyEvents;
  return refusedAsNull(() => getEventsData(site.id, range, site.timezone));
}

/** Reports → Acquisition with no data: for an organization without sites, and while the backend has no stats API. */
export const emptyAcquisition: AcquisitionData = {
  range: null,
  breakdowns: { channel: [], source: [], medium: [], campaign: [], term: [], content: [] },
};

/**
 * The top values of each dimension for one site and range, each mapped by `toShares`; null while the backend has no
 * stats API.
 */
async function getBreakdowns<D extends Schemas["Dimension"]>(
  siteId: string,
  range: RangeQuery,
  dimensions: readonly D[],
  toShares: (breakdown: Schemas["StatsBreakdown"]) => BreakdownShare[],
): Promise<{ range: DashboardRange; breakdowns: Record<D, BreakdownShare[]> } | null> {
  const source = await getDataSource();
  let results;
  try {
    results = await Promise.all(
      dimensions.map((dimension) => source.getBreakdown(siteId, { ...range, dimension, limit: BREAKDOWN_ROWS })),
    );
  } catch (error) {
    if (isMissingEndpoint(error)) return null;
    throw error;
  }
  const { from, to, timezone } = results[0].range;
  return {
    range: { from, to, timezone },
    breakdowns: Object.fromEntries(dimensions.map((dimension, i) => [dimension, toShares(results[i])])) as Record<
      D,
      BreakdownShare[]
    >,
  };
}

/** Reports → Acquisition for one site and range: the top values of each acquisition dimension. */
export async function getAcquisitionData(siteId: string, range: RangeQuery = { range: DEFAULT_RANGE }): Promise<AcquisitionData> {
  return (await getBreakdowns(siteId, range, ACQUISITION_DIMENSIONS, (breakdown) => toBreakdownShares(breakdown))) ?? emptyAcquisition;
}

/** Reports → Acquisition for the site and the URL's range: empty without a site, null for a range the API refuses. */
export async function getAcquisitionForRange(
  site: { id: string } | undefined,
  range: RangeQuery,
): Promise<AcquisitionData | null> {
  if (!site) return emptyAcquisition;
  return refusedAsNull(() => getAcquisitionData(site.id, range));
}

/** Reports → Locations with no data: for an organization without sites, and while the backend has no stats API. */
export const emptyLocations: LocationData = {
  range: null,
  breakdowns: { country: [], region: [], city: [] },
};

/** Reports → Locations for one site and range: the top countries, regions and cities. */
export async function getLocationData(siteId: string, range: RangeQuery = { range: DEFAULT_RANGE }): Promise<LocationData> {
  return (await getBreakdowns(siteId, range, LOCATION_DIMENSIONS, (breakdown) => toPlaceShares(breakdown))) ?? emptyLocations;
}

/** Reports → Locations for the site and the URL's range: empty without a site, null for a range the API refuses. */
export async function getLocationsForRange(
  site: { id: string } | undefined,
  range: RangeQuery,
): Promise<LocationData | null> {
  if (!site) return emptyLocations;
  return refusedAsNull(() => getLocationData(site.id, range));
}

/** Reports → Engagement with no data: for an organization without sites, and while the backend has no stats API. */
export const emptyEngagement: EngagementData = {
  range: null,
  visitDuration: { value: null, change: null },
  bounceRate: { value: null, change: null },
  viewsPerVisit: { value: null, change: null },
  pages: { entries: [], exits: [], pageviews: [] },
};

/** Number of pages fetched for each order of Reports → Engagement. */
const ENGAGEMENT_PAGES = 10;

/**
 * Reports → Engagement for one site and range: visit duration, bounce rate and views per visit with their change
 * against the period of the same length before, and the top pages by entries, by exits and by pageviews.
 */
export async function getEngagementData(
  siteId: string,
  range: RangeQuery = { range: DEFAULT_RANGE },
  timezone?: string,
): Promise<EngagementData> {
  const source = await getDataSource();
  const previous = previousAggregateEarly(siteId, range, timezone);
  let results;
  try {
    results = await Promise.all([
      source.getAggregate(siteId, { ...range, metrics: ["visit_duration", "bounce_rate", "views_per_visit"] }),
      ...PAGE_SORTS.map((sort) => source.getPages(siteId, { ...range, sort, limit: ENGAGEMENT_PAGES })),
    ] as const);
  } catch (error) {
    if (isMissingEndpoint(error)) return emptyEngagement;
    throw error;
  }
  const [current, ...pages] = results;
  const before = (await previous(current.range))?.results;
  const value = (now: number | null | undefined, then: number | null | undefined, scale = 1): PeriodValue => ({
    value: now == null ? null : Math.round(now * scale * 100) / 100,
    change: now == null || then == null ? null : percentChange(now, then),
  });
  const { from, to, timezone: zone } = current.range;
  return {
    range: { from, to, timezone: zone },
    visitDuration: value(current.results.visit_duration?.value, before?.visit_duration?.value),
    bounceRate: value(current.results.bounce_rate?.value, before?.bounce_rate?.value, 100),
    viewsPerVisit: value(current.results.views_per_visit?.value, before?.views_per_visit?.value),
    pages: Object.fromEntries(PAGE_SORTS.map((sort, i) => [sort, toPageStats(pages[i] as Schemas["StatsPages"])])) as EngagementData["pages"],
  };
}

/** Reports → Engagement for the site and the URL's range: empty without a site, null for a range the API refuses. */
export async function getEngagementForRange(
  site: { id: string; timezone: string } | undefined,
  range: RangeQuery,
): Promise<EngagementData | null> {
  if (!site) return emptyEngagement;
  return refusedAsNull(() => getEngagementData(site.id, range, site.timezone));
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
