import "server-only";

import type { Schemas } from "@openmetrics/api-client";
import { ApiError } from "@openmetrics/api-client";
import { getDataSource, getPublicDataSource } from "@/lib/data/source";
import { SHARE_TOKEN, type SharedRange } from "@/lib/shared-dashboard";

/** What the public page of a shared link shows. */
export type SharedDashboardState =
  | { state: "ready"; dashboard: Schemas["SharedDashboard"] }
  /** The link has a password, and no grant that works was sent. */
  | { state: "password"; siteName: string }
  /** Unknown, revoked or expired. */
  | { state: "gone" }
  | { state: "limited" }
  | { state: "failed" };

/**
 * The numbers of a shared link for its public page, with the grant of an earlier password if there is one. Calls the
 * backend without a session (`getPublicDataSource`): the token is the only authorization.
 */
export async function loadSharedDashboard(
  token: string,
  range: SharedRange,
  grant: string | undefined,
): Promise<SharedDashboardState> {
  if (!SHARE_TOKEN.test(token)) return { state: "gone" };
  const source = await getPublicDataSource();
  try {
    return { state: "ready", dashboard: await source.viewSharedDashboard({ token, range, grant: grant ?? null }) };
  } catch (error) {
    if (!(error instanceof ApiError)) return { state: "failed" };
    if (error.status === 404 || error.status === 400 || error.status === 422) return { state: "gone" };
    if (error.status === 429) return { state: "limited" };
    if (error.status === 403) {
      try {
        return { state: "password", siteName: (await source.describeSharedDashboard(token)).site_name };
      } catch (described) {
        if (described instanceof ApiError && described.status === 404) return { state: "gone" };
        if (described instanceof ApiError && described.status === 429) return { state: "limited" };
        return { state: "failed" };
      }
    }
    return { state: "failed" };
  }
}

/**
 * The site's shared links for Settings → Sharing, which only owners and admins see; `null` when the backend cannot
 * read them (a server error), so the tab says so and the other tabs still show.
 */
export async function getSharedLinks(siteId: string): Promise<Schemas["SharedLink"][] | null> {
  try {
    return await (await getDataSource()).listSharedLinks(siteId);
  } catch (error) {
    if (error instanceof ApiError && error.status >= 500) return null;
    throw error;
  }
}
