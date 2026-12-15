import { shiftDate } from "@/lib/data/dates";
import { toCountryShares, toDeviceShares, toPageShares, toStatMetrics, toTrafficPoints } from "@/lib/data/mappers";
import { isMissingEndpoint } from "@/lib/data/missing-endpoint";
import { getDataSource, type AggregateQuery } from "@/lib/data/source";
import type { DashboardData } from "@/lib/data/types";

/** Number of rows fetched for the breakdown cards; shares are computed over these rows. */
const BREAKDOWN_ROWS = 100;

/**
 * Everything the dashboard shows for one site and range.
 *
 * The cards' change values compare the range with the period of the same length just before it.
 * TODO(P2, comparisons): use the comparison support of the stats API once it exists.
 */
export async function getDashboardData(
  siteId: string,
  range: Exclude<AggregateQuery["range"], "custom" | undefined> = "30d",
): Promise<DashboardData> {
  const source = await getDataSource();
  let results;
  try {
    results = await Promise.all([
      source.getAggregate(siteId, { range }),
      source.getTimeseries(siteId, { range, interval: "day" }),
      source.getBreakdown(siteId, { range, dimension: "country", limit: BREAKDOWN_ROWS }),
      source.getBreakdown(siteId, { range, dimension: "page", limit: BREAKDOWN_ROWS }),
      source.getBreakdown(siteId, { range, dimension: "device", limit: BREAKDOWN_ROWS }),
    ]);
  } catch (error) {
    if (isMissingEndpoint(error)) return emptyDashboard;
    throw error;
  }
  const [current, series, countries, pages, devices] = results;
  const { from, days } = current.range;
  const previous = await source
    .getAggregate(siteId, { range: "custom", from: shiftDate(from, -days), to: shiftDate(from, -1) })
    // The previous period can lie before the retention limit; then there is no change value.
    .catch(() => null);

  return {
    stats: toStatMetrics(current, previous, series),
    traffic: toTrafficPoints(series),
    countries: toCountryShares(countries),
    topPages: toPageShares(pages),
    devices: toDeviceShares(devices),
  };
}

/** The dashboard with no data: for an organization without sites, and while the backend has no stats API. */
export const emptyDashboard: DashboardData = { stats: [], traffic: [], countries: [], topPages: [], devices: [] };
