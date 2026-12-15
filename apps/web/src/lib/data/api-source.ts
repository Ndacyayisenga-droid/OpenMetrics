import type { ApiClient } from "@openmetrics/api-client";
import { callBackend } from "@/lib/api/backend";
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
 * The data source over the API, through the client generated from contracts/openapi.yaml (made by
 * `createBackendClient`, which adds the access token and logging). Every call goes through
 * `callBackend`, which turns error responses into errors error.tsx can explain.
 */
export function createApiSource(client: ApiClient): DataSource {

  return {
    getMe: () => callBackend(client.GET("/api/v1/me")),

    listOrganizations: () =>
      allPages((cursor) => callBackend(client.GET("/api/v1/organizations", { params: { query: { cursor, limit: 100 } } }))),

    listSites: (organizationId) =>
      allPages((cursor) =>
        callBackend(
          client.GET("/api/v1/organizations/{organization_id}/sites", {
            params: { path: { organization_id: organizationId }, query: { cursor, limit: 100 } },
          }),
        ),
      ),

    createSite: (organizationId, site, idempotencyKey) =>
      callBackend(
        client.POST("/api/v1/organizations/{organization_id}/sites", {
          params: { path: { organization_id: organizationId }, header: { "Idempotency-Key": idempotencyKey } },
          body: site,
        }),
      ),

    deleteSite: (siteId, idempotencyKey) =>
      callBackend(
        client.DELETE("/api/v1/sites/{site_id}", {
          params: { path: { site_id: siteId }, header: { "Idempotency-Key": idempotencyKey } },
        }),
      ),

    getInstallation: (siteId) =>
      callBackend(client.GET("/api/v1/sites/{site_id}/installation", { params: { path: { site_id: siteId } } })),

    getAggregate: (siteId, query) =>
      callBackend(client.GET("/api/v1/sites/{site_id}/stats/aggregate", { params: { path: { site_id: siteId }, query } })),

    getTimeseries: (siteId, query) =>
      callBackend(client.GET("/api/v1/sites/{site_id}/stats/timeseries", { params: { path: { site_id: siteId }, query } })),

    getBreakdown: (siteId, query) =>
      callBackend(client.GET("/api/v1/sites/{site_id}/stats/breakdown", { params: { path: { site_id: siteId }, query } })),

    getUsage: (organizationId, query) =>
      callBackend(
        client.GET("/api/v1/organizations/{organization_id}/usage", {
          params: { path: { organization_id: organizationId }, query },
        }),
      ),
  };
}
