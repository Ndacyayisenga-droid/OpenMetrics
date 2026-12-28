import { isoDate, startOfMonth } from "@/lib/data/dates";
import { toUsageSummary } from "@/lib/data/mappers";
import { getCurrentOrganization } from "@/lib/data/sites";
import { getDataSource } from "@/lib/data/source";
import type { UsageSummary } from "@/lib/data/types";

/** Billable events this month and in the four months before it, for Billing & Usage. */
export async function getUsageSummary(now: Date): Promise<UsageSummary> {
  const organization = await getCurrentOrganization();
  if (!organization) return { eventsUsed: 0, countedThrough: null, history: [], period: null };
  const usage = await (await getDataSource()).getUsage(organization.id, {
    from: isoDate(startOfMonth(now, 4)),
    to: isoDate(now),
  });
  return toUsageSummary(usage);
}

