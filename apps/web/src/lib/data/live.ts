import { getDataSource } from "@/lib/data/source";
import type { LiveData } from "@/lib/data/types";

/**
 * The site's live activity (`stats/live`) in the environment, production if omitted, of the events matching the
 * filters, or null when it cannot be read: the live page then says so and tries again at its next refresh, instead of
 * failing.
 */
export async function getLiveData(siteId: string, environment?: string, filter?: string[]): Promise<LiveData | null> {
  let live;
  try {
    live = await (await getDataSource()).getLive(siteId, environment, filter);
  } catch {
    return null;
  }
  return {
    visitorsNow: live.visitors_now,
    asOf: live.as_of,
    minutes: live.minutes.map(({ minute, pageviews, visitors }) => ({ minute, pageviews, visitors })),
    pages: live.pages.map(({ page, visitors, pageviews }) => ({ page, visitors, pageviews })),
    sources: live.sources.map(({ source, visitors }) => ({ source: source ?? null, visitors })),
  };
}
