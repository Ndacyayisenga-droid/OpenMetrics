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

/**
 * The site's email report schedules for Reports → Email reports, which only owners and admins see; `null` when the
 * backend cannot read them (a server error), so the tab says so and the other tabs still show.
 */
export async function getReportSchedules(siteId: string): Promise<Schemas["ReportSchedule"][] | null> {
  try {
    return await (await getDataSource()).listReportSchedules(siteId);
  } catch (error) {
    if (error instanceof ApiError && error.status >= 500) return null;
    throw error;
  }
}
