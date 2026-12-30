import { getDataSource } from "@/lib/data/source";
import { isMissingEndpoint } from "@/lib/data/missing-endpoint";
import { refusedAsNull } from "@/lib/data/stats";
import type { RevenueData } from "@/lib/data/types";
import { comparedWith, percentChange } from "@/lib/data/mappers";
import type { CompareQuery, RangeQuery } from "@/lib/search-params";

/** A comparison amount as a number, or undefined without a comparison. */
const compared = (amount: string | undefined) => (amount === undefined ? undefined : Number(amount));

/** No revenue: for an organization without sites, and while the backend has no revenue endpoint. */
export const emptyRevenue: RevenueData = {
  currency: null,
  total: { gross: "0", refunds: "0", net: "0" },
  revenueEvents: 0,
  refundEvents: 0,
  rates: null,
  currencies: [],
  days: [],
  change: { gross: null, refunds: null, net: null },
  comparedWith: null,
};

/**
 * The site's revenue in the range and the URL's filters, in its reporting currency (`stats/revenue`), with each total's
 * change against the comparison if any.
 */
export async function getRevenueData(siteId: string, query: RangeQuery, compare: CompareQuery = {}): Promise<RevenueData> {
  let revenue;
  try {
    revenue = await (await getDataSource()).getRevenue(siteId, { ...query, ...compare });
  } catch (error) {
    if (isMissingEndpoint(error)) return emptyRevenue;
    throw error;
  }
  return {
    currency: revenue.reporting_currency,
    total: { gross: revenue.gross, refunds: revenue.refunds, net: revenue.net },
    revenueEvents: revenue.revenue_events,
    refundEvents: revenue.refund_events,
    rates: revenue.rates ? { from: revenue.rates.first_date, to: revenue.rates.last_date } : null,
    currencies: revenue.currencies.map((row) => ({
      currency: row.currency,
      gross: row.gross,
      refunds: row.refunds,
      net: row.net,
      revenueEvents: row.revenue_events,
      refundEvents: row.refund_events,
      unconvertedEvents: row.unconverted_events,
    })),
    days: revenue.days.map(({ date, gross, refunds, net }) => ({ date, gross, refunds, net })),
    change: {
      gross: percentChange(Number(revenue.gross), compared(revenue.comparison?.gross)),
      refunds: percentChange(Number(revenue.refunds), compared(revenue.comparison?.refunds)),
      net: percentChange(Number(revenue.net), compared(revenue.comparison?.net)),
    },
    comparedWith: comparedWith(compare.compare, revenue.comparison?.range),
  };
}

/** The revenue for the site and the URL's range: empty without a site, null for a range the stats API refuses. */
export async function getRevenueForRange(
  site: { id: string } | undefined,
  query: RangeQuery,
  compare: CompareQuery = {},
): Promise<RevenueData | null> {
  if (!site) return emptyRevenue;
  return refusedAsNull(() => getRevenueData(site.id, query, compare));
}
