import { createApiClient, unwrap, type ApiClientOptions } from "@openmetrics/api-client";
import type { DataSource } from "@/lib/data/source";

/** Pages are followed up to this limit, so a broken cursor cannot loop forever. */
const MAX_PAGES = 50;

async function allPages<T>(
  fetchPage: (cursor: string | undefined) => Promise<{ data: T[]; next_cursor: string | null }>,
): Promise<T[]> {
  const items: T[] = [];
  let cursor: string | undefined;
  for (let page = 0; page < MAX_PAGES; page++) {
    const result = await fetchPage(cursor);
    items.push(...result.data);
    if (!result.next_cursor) return items;
    cursor = result.next_cursor;
  }
  throw new Error(`Stopped after ${MAX_PAGES} pages`);
}

/**
 * The real backend, through the client generated from contracts/openapi.yaml. Runs on the server
 * only, because it sends the user's access token.
 *
 * TODO(P1-07, #37): pass `getAccessToken` from src/lib/auth/session.ts.
 */
export function createApiSource(options: ApiClientOptions): DataSource {
  const client = createApiClient(options);

  return {
    getMe: () => unwrap(client.GET("/api/v1/me")),

    listOrganizations: () =>
      allPages((cursor) => unwrap(client.GET("/api/v1/organizations", { params: { query: { cursor, limit: 100 } } }))),

    listSites: (organizationId) =>
      allPages((cursor) =>
        unwrap(
          client.GET("/api/v1/organizations/{organization_id}/sites", {
            params: { path: { organization_id: organizationId }, query: { cursor, limit: 100 } },
          }),
        ),
      ),

    getInstallation: (siteId) =>
      unwrap(client.GET("/api/v1/sites/{site_id}/installation", { params: { path: { site_id: siteId } } })),

    getAggregate: (siteId, query) =>
      unwrap(client.GET("/api/v1/sites/{site_id}/stats/aggregate", { params: { path: { site_id: siteId }, query } })),

    getTimeseries: (siteId, query) =>
      unwrap(client.GET("/api/v1/sites/{site_id}/stats/timeseries", { params: { path: { site_id: siteId }, query } })),

    getBreakdown: (siteId, query) =>
      unwrap(client.GET("/api/v1/sites/{site_id}/stats/breakdown", { params: { path: { site_id: siteId }, query } })),

    getUsage: (organizationId, query) =>
      unwrap(
        client.GET("/api/v1/organizations/{organization_id}/usage", {
          params: { path: { organization_id: organizationId }, query },
        }),
      ),
  };
}
