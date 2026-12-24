import type { Schemas } from "@openmetrics/api-client";
import { getDataSource } from "@/lib/data/source";
import { isMissingEndpoint } from "@/lib/data/missing-endpoint";
import { refusedAsNull } from "@/lib/data/stats";
import type { FunnelDef, FunnelsData, FunnelStepDef } from "@/lib/data/types";
import type { RangeQuery } from "@/lib/search-params";

/** The Funnels page with no data: for an organization without sites, and while the backend has no funnels API. */
export const emptyFunnels: FunnelsData = { range: null, funnels: [], selected: null };

const toPercent = (rate: number | null | undefined) => (rate == null ? null : Math.round(rate * 1000) / 10);

const toStep = (step: Schemas["FunnelStep"]): FunnelStepDef => ({
  type: step.type,
  path: step.path ?? null,
  eventName: step.event_name ?? null,
});

const toFunnel = (funnel: Schemas["Funnel"]): FunnelDef => ({
  id: funnel.id,
  name: funnel.name,
  steps: funnel.steps.map(toStep),
});

/**
 * The site's funnels, sorted by name, and the visits at each step of the one `funnelId` names (or the first, if it
 * names none of them) in the range, with the URL's filters.
 */
export async function getFunnelsData(siteId: string, query: RangeQuery, funnelId?: string | null): Promise<FunnelsData> {
  const source = await getDataSource();
  try {
    const funnels = (await source.listFunnels(siteId)).map(toFunnel);
    const funnel = funnels.find((f) => f.id === funnelId) ?? funnels[0];
    if (!funnel) return emptyFunnels;
    const stats = await source.getFunnelStats(siteId, funnel.id, query);
    const { from, to, timezone } = stats.range;
    return {
      range: { from, to, timezone },
      funnels,
      selected: {
        funnel,
        steps: stats.steps.map((step) => ({
          ...toStep(step),
          visits: step.visits,
          conversionRate: toPercent(step.conversion_rate),
          dropOff: step.drop_off,
          dropOffRate: toPercent(step.drop_off_rate),
        })),
      },
    };
  } catch (error) {
    if (isMissingEndpoint(error)) return emptyFunnels;
    throw error;
  }
}

/** The funnels for the site and the URL's range: empty without a site, null for a range the stats API refuses. */
export async function getFunnelsForRange(
  site: { id: string } | undefined,
  query: RangeQuery,
  funnelId?: string | null,
): Promise<FunnelsData | null> {
  if (!site) return emptyFunnels;
  return refusedAsNull(() => getFunnelsData(site.id, query, funnelId));
}
