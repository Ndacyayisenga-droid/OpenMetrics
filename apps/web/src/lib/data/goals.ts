import { getDataSource } from "@/lib/data/source";
import { isMissingEndpoint } from "@/lib/data/missing-endpoint";
import { refusedAsNull } from "@/lib/data/stats";
import type { GoalRow, GoalsData } from "@/lib/data/types";
import { comparedWith, percentChange } from "@/lib/data/mappers";
import type { CompareQuery, RangeQuery } from "@/lib/search-params";

/** The Goals page with no data: for an organization without sites, and while the backend has no goals API. */
export const emptyGoals: GoalsData = { range: null, goals: [], comparedWith: null };

/**
 * The site's goals, sorted by name, each with its conversions in the range and the URL's filters, and their change
 * against the comparison if any. The conversions
 * come from `stats/conversions`, the definitions from the goal list; a goal created between the two requests shows
 * with no conversions until the next load.
 */
export async function getGoalsData(siteId: string, query: RangeQuery, compare: CompareQuery = {}): Promise<GoalsData> {
  const source = await getDataSource();
  let goals, conversions;
  try {
    [goals, conversions] = await Promise.all([source.listGoals(siteId), source.getConversions(siteId, { ...query, ...compare })]);
  } catch (error) {
    if (isMissingEndpoint(error)) return emptyGoals;
    throw error;
  }
  const byId = new Map(conversions.goals.map((goal) => [goal.goal_id, goal]));
  const compared = conversions.comparison ? new Map(conversions.comparison.goals.map((goal) => [goal.goal_id, goal])) : null;
  const { from, to, timezone } = conversions.range;
  return {
    range: { from, to, timezone },
    comparedWith: comparedWith(compare.compare, conversions.comparison?.range),
    goals: goals.map((goal): GoalRow => {
      const converted = byId.get(goal.id);
      return {
        id: goal.id,
        name: goal.name,
        type: goal.type,
        path: goal.path ?? null,
        eventName: goal.event_name ?? null,
        countBy: goal.count_by,
        conversions: converted?.conversions ?? 0,
        total: converted?.total ?? 0,
        rate: converted?.conversion_rate == null ? null : Math.round(converted.conversion_rate * 1000) / 10,
        change: compared ? percentChange(converted?.conversions ?? 0, compared.get(goal.id)?.conversions) : null,
      };
    }),
  };
}

/** The goals for the site and the URL's range: empty without a site, null for a range the stats API refuses. */
export async function getGoalsForRange(
  site: { id: string } | undefined,
  query: RangeQuery,
  compare: CompareQuery = {},
): Promise<GoalsData | null> {
  if (!site) return emptyGoals;
  return refusedAsNull(() => getGoalsData(site.id, query, compare));
}
