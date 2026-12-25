// The query of the Event Explorer's stream route (src/app/(app)/explorer/stream/route.ts), checked before it reaches
// the backend, with the contract's patterns (`EnvironmentName`, `ExplorerEventName`).

const SITE_ID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const ENVIRONMENT = /^[a-z][a-z0-9_-]{0,31}$/;
const EVENT_NAME = /^[A-Za-z0-9_.:-]{1,120}$/;

/** The stream's query: `site`, and optionally `environment` and `event_name`; null when one is invalid. */
export function streamQuery(url: URL): { site: string; environment: string | null; eventName: string | null } | null {
  const site = url.searchParams.get("site") ?? "";
  const environment = url.searchParams.get("environment") || null;
  const eventName = url.searchParams.get("event_name") || null;
  if (!SITE_ID.test(site)) return null;
  if (environment !== null && !ENVIRONMENT.test(environment)) return null;
  if (eventName !== null && !EVENT_NAME.test(eventName)) return null;
  return { site, environment, eventName };
}
