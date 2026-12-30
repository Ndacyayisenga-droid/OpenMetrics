// The query of the Event Explorer's stream route (src/app/(app)/explorer/stream/route.ts), checked before it reaches
// the backend, with the contract's patterns (`EnvironmentName`, `ExplorerEventName`, the Explorer's filters).

import { toExplorerFilters, type ExplorerFilters } from "@/lib/explorer-filters";

const SITE_ID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const ENVIRONMENT = /^[a-z][a-z0-9_-]{0,31}$/;
const EVENT_NAME = /^[A-Za-z0-9_.:-]{1,120}$/;

export interface StreamQuery {
  site: string;
  environment: string | null;
  eventName: string | null;
  /** The path, country and property filters; the window does not apply to the stream. */
  filters: ExplorerFilters;
}

/**
 * The stream's query: `site`, and optionally `environment`, `event_name`, `path`, `country` and `property`; null when
 * one is invalid.
 */
export function streamQuery(url: URL): StreamQuery | null {
  const site = url.searchParams.get("site") ?? "";
  const environment = url.searchParams.get("environment") || null;
  const eventName = url.searchParams.get("event_name") || null;
  if (!SITE_ID.test(site)) return null;
  if (environment !== null && !ENVIRONMENT.test(environment)) return null;
  if (eventName !== null && !EVENT_NAME.test(eventName)) return null;
  const raw = { path: url.searchParams.get("path"), country: url.searchParams.get("country"), property: url.searchParams.get("property") };
  const filters = toExplorerFilters(raw);
  if ((raw.path && !filters.path) || (raw.country && !filters.country) || (raw.property && !filters.property)) return null;
  return { site, environment, eventName, filters };
}
