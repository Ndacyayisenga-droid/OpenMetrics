"use server";

import { unstable_rethrow } from "next/navigation";
import type { Schemas } from "@openmetrics/api-client";
import { getDataSource } from "@/lib/data/source";

// Onboarding checks whether the site's first event arrived through this action, so the browser never sees the
// access token. The backend checks that the signed-in user may read the site.

/** The site's installation status, or null when it cannot be read right now (the check is tried again). */
export async function checkInstallation(siteId: string): Promise<Schemas["Installation"] | null> {
  try {
    return await (await getDataSource()).getInstallation(String(siteId));
  } catch (error) {
    unstable_rethrow(error);
    return null;
  }
}
