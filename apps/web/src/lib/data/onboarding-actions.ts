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

/** How many of the latest rejected events onboarding shows while it waits for the first event. */
const REJECTIONS_SHOWN = 3;

/** A rejected event, as onboarding shows it: when, the reason code and what was wrong. */
export interface Rejection {
  id: string;
  receivedAt: string;
  code: Schemas["ReasonCode"];
  detail: string | null;
}

/**
 * The latest events of the site's production environment that ingest rejected, newest first: why a site that sends
 * events still has none. Empty when they cannot be read right now.
 */
export async function recentRejections(siteId: string): Promise<Rejection[]> {
  try {
    const page = await (await getDataSource()).listDiagnostics(String(siteId), { outcome: "rejected", limit: REJECTIONS_SHOWN });
    return page.data.map(({ id, received_at, code, detail }) => ({ id, receivedAt: received_at, code, detail }));
  } catch (error) {
    unstable_rethrow(error);
    return [];
  }
}
