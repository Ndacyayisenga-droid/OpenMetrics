"use server";

import { getVisitorsNow } from "@/lib/data/stats";

// The dashboard's Visitors now count refreshes through this action, so the browser never sees the access token. The
// backend checks that the signed-in user may read the site.

/**
 * Visitors now for the site's environment (production if omitted), or null when it cannot be read (also for a site
 * the user may not read, or an environment it does not have).
 */
export async function refreshVisitorsNow(siteId: string, environment?: string): Promise<number | null> {
  return getVisitorsNow(String(siteId), environment === undefined ? undefined : String(environment));
}
