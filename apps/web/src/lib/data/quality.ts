import { getDataSource } from "@/lib/data/source";
import type { DataQuality, QualityCounts } from "@/lib/data/types";
import { toEnvironmentQuery } from "@/lib/search-params";

/** An environment's data quality over the last `days` UTC days, today included (`getDataQuality`). */
export async function getDataQuality(siteId: string, environment: string | null, days: number): Promise<DataQuality> {
  const quality = await (await getDataSource()).getDataQuality(siteId, { ...toEnvironmentQuery(environment), days });
  return {
    from: quality.from,
    to: quality.to,
    totals: quality.totals,
    events: quality.events.map(({ event_name, stored, warned, rejected, duplicates }) => ({
      eventName: event_name ?? null,
      stored,
      warned,
      rejected,
      duplicates,
    })),
    codes: quality.codes,
    days: quality.days,
  };
}

/** The events ingest received: stored, rejected and the further copies. */
export const receivedOf = (counts: QualityCounts): number => counts.stored + counts.rejected + counts.duplicates;

/** `part` as a percentage of `whole`, 0 when there is nothing. */
export const shareOf = (part: number, whole: number): number => (whole === 0 ? 0 : (part / whole) * 100);
