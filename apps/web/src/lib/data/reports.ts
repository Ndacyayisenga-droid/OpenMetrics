import type { Schemas } from "@openmetrics/api-client";
import { ApiError } from "@openmetrics/api-client";
import { getDataSource } from "@/lib/data/source";

/**
 * The site's custom reports for Reports → Custom, sorted by name. A list the backend cannot read (a server error)
 * shows as no reports instead of failing the page, which shows the other tabs too; other failures, such as an expired
 * session, still fail it.
 */
export async function getReports(siteId: string | undefined): Promise<Schemas["Report"][]> {
  if (!siteId) return [];
  try {
    return await (await getDataSource()).listReports(siteId);
  } catch (error) {
    if (error instanceof ApiError && error.status >= 500) return [];
    throw error;
  }
}
