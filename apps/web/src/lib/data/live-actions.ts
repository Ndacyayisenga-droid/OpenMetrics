"use server";

import { getLiveData } from "@/lib/data/live";
import type { LiveData } from "@/lib/data/types";

// The live page refreshes through this action, so the browser never sees the access token. The backend checks that
// the signed-in user may read the site.

/**
 * The site's live activity in the environment (production if omitted), or null when it cannot be read (also for a
 * site the user may not read, or an environment it does not have).
 */
export async function refreshLive(siteId: string, environment?: string): Promise<LiveData | null> {
  return getLiveData(String(siteId), environment === undefined ? undefined : String(environment));
}
