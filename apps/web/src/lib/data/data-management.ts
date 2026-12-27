import type { Schemas } from "@openmetrics/api-client";
import { dateIn } from "@/lib/data/dates";
import { getDataSource } from "@/lib/data/source";

/** A site's exports, export schedules, imports and data deletions, for Settings → Data. A list that could not be loaded is `null`. */
export interface DataManagement {
  siteId: string;
  /** Today in the site's timezone, the latest date an export may end on. */
  today: string;
  environments: string[];
  exports: Schemas["Export"][] | null;
  schedules: Schemas["ExportSchedule"][] | null;
  imports: Schemas["Import"][] | null;
  deletions: Schemas["DeletionRequest"][] | null;
}

/**
 * Loads the lists of Settings → Data at once. Each list fails on its own: the tab still shows the others, and says
 * which one could not be loaded.
 */
export async function getDataManagement(site: Schemas["Site"]): Promise<DataManagement> {
  const source = await getDataSource();
  const [environments, exports, schedules, imports, deletions] = await Promise.allSettled([
    source.listEnvironments(site.id),
    source.listExports(site.id),
    source.listExportSchedules(site.id),
    source.listImports(site.id),
    source.listDeletionRequests(site.id),
  ]);
  const value = <T,>(result: PromiseSettledResult<T>): T | null => (result.status === "fulfilled" ? result.value : null);
  return {
    siteId: site.id,
    today: dateIn(site.timezone),
    environments: value(environments)?.map((environment) => environment.name) ?? ["production"],
    exports: value(exports),
    schedules: value(schedules),
    imports: value(imports),
    deletions: value(deletions),
  };
}
