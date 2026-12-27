import { getDataSource } from "@/lib/data/source";
import type { TrafficSpike } from "@/lib/data/types";
import { toEnvironmentQuery } from "@/lib/search-params";

/** How many local dates, today included, are checked for traffic spikes. */
export const SPIKE_DAYS = 30;

/** The flagged days of an environment's last {@link SPIKE_DAYS} local dates, oldest first (`listTrafficSpikes`). */
export async function getTrafficSpikes(siteId: string, environment: string | null): Promise<TrafficSpike[]> {
  const spikes = await (await getDataSource()).listTrafficSpikes(siteId, {
    ...toEnvironmentQuery(environment),
    days: SPIKE_DAYS,
  });
  return spikes.spikes.map(({ date, events, expected, ratio, peak_hour, peak_hour_events }) => ({
    date,
    events,
    expected,
    ratio,
    peakHour: peak_hour,
    peakHourEvents: peak_hour_events,
  }));
}
