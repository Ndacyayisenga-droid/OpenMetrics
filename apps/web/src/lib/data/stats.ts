import { ApiError, type Schemas } from "@openmetrics/api-client";
import {
  comparedWith,
  percentChange,
  pointsChange,
  toBreakdownShares,
  toCountryShares,
  toDeviceShares,
  toEventCounts,
  toEventPoints,
  toPageShares,
  toPageStats,
  toPlaceShares,
  toConversionsMetric,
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
  type OverviewData,
  type PeriodValue,
} from "@/lib/data/types";
import { DEFAULT_COMPARE, DEFAULT_RANGE, isSingleDay, type AcquisitionCount, type CompareQuery, type RangeQuery } from "@/lib/search-params";

/** Number of rows fetched for the breakdown cards; shares are computed over these rows. */
const BREAKDOWN_ROWS = 100;

/**
 * Everything the dashboard shows for one site and range. The trend is by the hour for a range of one day, by day
 * otherwise. The cards' change values and the traffic chart's second line come from the comparison, if any.
 */
export async function getDashboardData(
  siteId: string,
  range: RangeQuery = { range: DEFAULT_RANGE },
  compare: CompareQuery = { compare: DEFAULT_COMPARE },
): Promise<DashboardData> {
  const source = await getDataSource();
  let results;
  try {
    results = await Promise.all([
      source.getAggregate(siteId, { ...range, ...compare }),
      source.getTimeseries(siteId, { ...range, ...compare, interval: isSingleDay(range) ? "hour" : "day" }),
      source.getBreakdown(siteId, { ...range, dimension: "country", limit: BREAKDOWN_ROWS }),
      source.getBreakdown(siteId, { ...range, dimension: "page", limit: BREAKDOWN_ROWS }),
      source.getBreakdown(siteId, { ...range, dimension: "device", limit: BREAKDOWN_ROWS }),
      source.getBreakdown(siteId, { ...range, dimension: "browser", limit: BREAKDOWN_ROWS }),
      source.getBreakdown(siteId, { ...range, dimension: "os", limit: BREAKDOWN_ROWS }),
      // Without the goals API the dashboard keeps its Custom events card.
      source.getConversions(siteId, { ...range, ...compare }).catch((error: unknown) => {
        if (isMissingEndpoint(error)) return null;
        throw error;
      }),
    ]);
  } catch (error) {
    if (isMissingEndpoint(error)) return emptyDashboard;
    throw error;
  }
  const [current, series, countries, pages, devices, browsers, operatingSystems, conversions] = results;
  const stats = toStatMetrics(current, series, comparedWith(compare.compare, current.comparison?.range));
  const conversionsCard = toConversionsMetric(conversions, comparedWith(compare.compare, conversions?.comparison?.range));
  const { from, to } = current.range;

  return {
    range: { from, to, timezone: current.range.timezone },
    comparison: current.comparison
      ? { from: current.comparison.range.from, to: current.comparison.range.to, timezone: current.comparison.range.timezone }
      : null,
    stats: conversionsCard ? stats.map((stat) => (stat.id === "customEvents" ? conversionsCard : stat)) : stats,
    traffic: toTrafficPoints(series),
    countries: toCountryShares(countries),
    topPages: toPageShares(pages),
    devices: toDeviceShares(devices),
    browsers: toValueShares(browsers),
    operatingSystems: toValueShares(operatingSystems),
  };
}

/** The cards of Reports → Overview, in this order. */
const OVERVIEW_STATS = ["visitors", "visits", "pageviews", "bounceRate"];

/**
 * Reports → Overview for one site and range: the main numbers with their changes against the comparison, and the
 * traffic by day (by the hour for a range of one day), as the dashboard shows them.
 */
export async function getOverviewData(
  siteId: string,
  range: RangeQuery = { range: DEFAULT_RANGE },
  compare: CompareQuery = { compare: DEFAULT_COMPARE },
): Promise<OverviewData> {
  const source = await getDataSource();
  let current, series;
  try {
    [current, series] = await Promise.all([
      source.getAggregate(siteId, { ...range, ...compare }),
      source.getTimeseries(siteId, { ...range, ...compare, interval: isSingleDay(range) ? "hour" : "day" }),
    ]);
  } catch (error) {
    if (isMissingEndpoint(error)) return emptyOverview;
    throw error;
  }
  const stats = toStatMetrics(current, series, comparedWith(compare.compare, current.comparison?.range));
  return {
    range: { from: current.range.from, to: current.range.to, timezone: current.range.timezone },
    stats: OVERVIEW_STATS.flatMap((id) => stats.filter((stat) => stat.id === id)),
    traffic: toTrafficPoints(series),
  };
}

/** Reports → Overview with no data: for an organization without sites, and while the backend has no stats API. */
export const emptyOverview: OverviewData = { range: null, stats: [], traffic: [] };

/** Reports → Overview for the site and the URL's range: empty without a site, null for a range the API refuses. */
export async function getOverviewForRange(
  site: { id: string } | undefined,
  range: RangeQuery,
  compare?: CompareQuery,
): Promise<OverviewData | null> {
  if (!site) return emptyOverview;
  return refusedAsNull(() => getOverviewData(site.id, range, compare));
}

/** The dashboard with no data: for an organization without sites, and while the backend has no stats API. */
export const emptyDashboard: DashboardData = {
  range: null,
  comparison: null,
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
  site: { id: string } | undefined,
  range: RangeQuery,
  compare?: CompareQuery,
): Promise<DashboardData | null> {
  if (!site) return emptyDashboard;
  return refusedAsNull(() => getDashboardData(site.id, range, compare));
}

/** The result of `load`, or null when the stats API refuses the range (`validation_failed`). */
export async function refusedAsNull<T>(load: () => Promise<T>): Promise<T | null> {
  try {
    return await load();
  } catch (error) {
    if (error instanceof ApiError && error.code === "validation_failed") return null;
    throw error;
  }
}

/** The Events page with no data: for an organization without sites, and while the backend has no stats API. */
export const emptyEvents: EventsData = {
  range: null,
  total: 0,
  change: null,
  comparedWith: null,
  names: [],
  moreNames: false,
  trend: [],
};

/**
 * The Events page's counts for one site and range: custom events in total and per day (by the hour for one day), and
 * the first page of event names. Property analysis comes in Phase 3 (Event Explorer).
 */
export async function getEventsData(
  siteId: string,
  range: RangeQuery = { range: DEFAULT_RANGE },
  compare: CompareQuery = { compare: DEFAULT_COMPARE },
): Promise<EventsData> {
  const source = await getDataSource();
  let results;
  try {
    results = await Promise.all([
      source.getAggregate(siteId, { ...range, ...compare, metrics: ["custom_events"] }),
      source.getTimeseries(siteId, {
        ...range,
        ...compare,
        interval: isSingleDay(range) ? "hour" : "day",
        metrics: ["custom_events"],
      }),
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
    change: current.comparison ? percentChange(total, current.comparison.results.custom_events?.value) : null,
    comparedWith: comparedWith(compare.compare, current.comparison?.range),
    names: toEventCounts(events),
    moreNames: events.next_cursor !== null,
    trend: toEventPoints(series),
  };
}

/** The Events page for the site and the URL's range: empty without a site, null for a range the API refuses. */
export async function getEventsForRange(
  site: { id: string } | undefined,
  range: RangeQuery,
  compare?: CompareQuery,
): Promise<EventsData | null> {
  if (!site) return emptyEvents;
  return refusedAsNull(() => getEventsData(site.id, range, compare));
}

/** Reports → Acquisition with no data: for an organization without sites, and while the backend has no stats API. */
export const emptyAcquisition: AcquisitionData = {
  range: null,
  count: "pageviews",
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
  count: AcquisitionCount = "pageviews",
): Promise<{ range: DashboardRange; breakdowns: Record<D, BreakdownShare[]>; notCollected: D[] } | null> {
  const source = await getDataSource();
  let results;
  try {
    results = await Promise.all(
      dimensions.map((dimension) =>
        source.getBreakdown(siteId, {
          ...range,
          dimension,
          limit: BREAKDOWN_ROWS,
          // Only sent for visits, so a backend without `count` answers the default as before.
          ...(count === "visits" && { count }),
        }),
      ),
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
    // Dimensions the site no longer stores (region and city, by its location precision).
    notCollected: dimensions.filter((_, i) => results[i].not_collected === true),
  };
}

/**
 * Reports → Acquisition for one site and range: the top values of each acquisition dimension, over pageviews or over
 * visits by their first event (`count`).
 */
export async function getAcquisitionData(
  siteId: string,
  range: RangeQuery = { range: DEFAULT_RANGE },
  count: AcquisitionCount = "pageviews",
): Promise<AcquisitionData> {
  const data = await getBreakdowns(siteId, range, ACQUISITION_DIMENSIONS, (breakdown) => toBreakdownShares(breakdown), count);
  // Every acquisition dimension is always collected.
  return data ? { range: data.range, count, breakdowns: data.breakdowns } : { ...emptyAcquisition, count };
}

/** Reports → Acquisition for the site and the URL's range: empty without a site, null for a range the API refuses. */
export async function getAcquisitionForRange(
  site: { id: string } | undefined,
  range: RangeQuery,
  count: AcquisitionCount = "pageviews",
): Promise<AcquisitionData | null> {
  if (!site) return { ...emptyAcquisition, count };
  return refusedAsNull(() => getAcquisitionData(site.id, range, count));
}

/** Reports → Locations with no data: for an organization without sites, and while the backend has no stats API. */
export const emptyLocations: LocationData = {
  range: null,
  breakdowns: { country: [], region: [], city: [] },
  notCollected: [],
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
  visitDuration: { value: null, change: null, changeUnit: "percent" },
  bounceRate: { value: null, change: null, changeUnit: "points" },
  viewsPerVisit: { value: null, change: null, changeUnit: "percent" },
  pages: { entries: [], exits: [], pageviews: [] },
};

/** Number of pages fetched for each order of Reports → Engagement. */
const ENGAGEMENT_PAGES = 10;

/**
 * Reports → Engagement for one site and range: visit duration, bounce rate and views per visit with their change
 * against the comparison, if any, and the top pages by entries, by exits and by pageviews.
 */
export async function getEngagementData(
  siteId: string,
  range: RangeQuery = { range: DEFAULT_RANGE },
  compare: CompareQuery = { compare: DEFAULT_COMPARE },
): Promise<EngagementData> {
  const source = await getDataSource();
  let results;
  try {
    results = await Promise.all([
      source.getAggregate(siteId, { ...range, ...compare, metrics: ["visit_duration", "bounce_rate", "views_per_visit"] }),
      ...PAGE_SORTS.map((sort) => source.getPages(siteId, { ...range, sort, limit: ENGAGEMENT_PAGES })),
    ] as const);
  } catch (error) {
    if (isMissingEndpoint(error)) return emptyEngagement;
    throw error;
  }
  const [current, ...pages] = results;
  const before = current.comparison?.results;
  const value = (now: number | null | undefined, then: number | null | undefined, scale = 1): PeriodValue => ({
    value: now == null ? null : Math.round(now * scale * 100) / 100,
    change: now == null || then == null ? null : percentChange(now, then),
    changeUnit: "percent",
  });
  // A rate's change is its difference in percentage points, not a relative change.
  const rate = (now: number | null | undefined, then: number | null | undefined): PeriodValue => ({
    value: now == null ? null : Math.round(now * 100 * 100) / 100,
    change: now == null || then == null ? null : pointsChange(now * 100, then * 100),
    changeUnit: "points",
  });
  const { from, to, timezone: zone } = current.range;
  return {
    range: { from, to, timezone: zone },
    visitDuration: value(current.results.visit_duration?.value, before?.visit_duration?.value),
    bounceRate: rate(current.results.bounce_rate?.value, before?.bounce_rate?.value),
    viewsPerVisit: value(current.results.views_per_visit?.value, before?.views_per_visit?.value),
    pages: Object.fromEntries(PAGE_SORTS.map((sort, i) => [sort, toPageStats(pages[i] as Schemas["StatsPages"])])) as EngagementData["pages"],
  };
}

/** Reports → Engagement for the site and the URL's range: empty without a site, null for a range the API refuses. */
export async function getEngagementForRange(
  site: { id: string } | undefined,
  range: RangeQuery,
  compare?: CompareQuery,
): Promise<EngagementData | null> {
  if (!site) return emptyEngagement;
  return refusedAsNull(() => getEngagementData(site.id, range, compare));
}

/**
 * Visitors now: distinct visitors in the last five minutes, or null when the number cannot be read. The dashboard
 * still shows everything else then; the next refresh tries again.
 */
export async function getVisitorsNow(siteId: string, environment?: string): Promise<number | null> {
  const source = await getDataSource();
  try {
    return (await source.getRealtime(siteId, environment)).visitors_now;
  } catch {
    return null;
  }
}
