"use server";

import { getLiveData } from "@/lib/data/live";
import type { LiveData } from "@/lib/data/types";
import { toFilterQuery } from "@/lib/filters";

// The live page refreshes through this action, so the browser never sees the access token. The backend checks that
// the signed-in user may read the site.

/**
 * The site's live activity in the environment (production if omitted), of the events matching the valid filters, or null when it cannot be read (also for a
 * site the user may not read, or an environment it does not have).
 */
export async function refreshLive(siteId: string, environment?: string, filter?: string[]): Promise<LiveData | null> {
  const valid = Array.isArray(filter) ? toFilterQuery(filter.filter((text): text is string => typeof text === "string")).filter : undefined;
  return getLiveData(String(siteId), environment === undefined ? undefined : String(environment), valid);
}
