import { ApiError } from "@openmetrics/api-client";
import { shiftDate } from "@/lib/data/dates";
import { toCountryShares, toDeviceShares, toPageShares, toStatMetrics, toTrafficPoints } from "@/lib/data/mappers";
import { isMissingEndpoint } from "@/lib/data/missing-endpoint";
import { getDataSource } from "@/lib/data/source";
import type { DashboardData } from "@/lib/data/types";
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
    ]);
  } catch (error) {
    if (isMissingEndpoint(error)) return emptyDashboard;
    throw error;
  }
  const [current, series, countries, pages, devices] = results;
  const { from, to, days, timezone } = current.range;
  const previous = await source
    .getAggregate(siteId, { range: "custom", from: shiftDate(from, -days), to: shiftDate(from, -1) })
    // The previous period can lie before the retention limit; then there is no change value.
    .catch(() => null);

  return {
    range: { from, to, timezone },
    stats: toStatMetrics(current, previous, series),
    traffic: toTrafficPoints(series),
    countries: toCountryShares(countries),
    topPages: toPageShares(pages),
    devices: toDeviceShares(devices),
  };
}

/** The dashboard with no data: for an organization without sites, and while the backend has no stats API. */
export const emptyDashboard: DashboardData = {
  range: null,
  stats: [],
  traffic: [],
  countries: [],
  topPages: [],
  devices: [],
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
  try {
    return await getDashboardData(siteId, range);
  } catch (error) {
    if (error instanceof ApiError && error.code === "validation_failed") return null;
    throw error;
  }
}
