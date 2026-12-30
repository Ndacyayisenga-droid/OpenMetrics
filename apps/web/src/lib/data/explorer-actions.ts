"use server";

import { getExplorerEvents, getRejectedEvents } from "@/lib/data/explorer";
import type { ExplorerEventPage, RejectedEventPage } from "@/lib/data/types";
import { NO_FILTERS, toExplorerFilters, type ExplorerFilters } from "@/lib/explorer-filters";

// The Explorer loads further pages through these actions, so the browser never sees the access token. The backend
// checks that the signed-in user may read the site and validates every parameter.

const text = (value: unknown) => (typeof value === "string" && value !== "" ? value : null);

/** A further page of events, or null when it cannot be read. */
export async function loadExplorerEvents(
  siteId: string,
  environment: string | null,
  eventName: string | null,
  filters: ExplorerFilters,
  cursor: string | null,
): Promise<ExplorerEventPage | null> {
  const raw = typeof filters === "object" && filters !== null ? filters : NO_FILTERS;
  return getExplorerEvents(String(siteId), {
    environment: text(environment),
    eventName: text(eventName),
    filters: toExplorerFilters({ path: text(raw.path), country: text(raw.country), property: text(raw.property), window: text(raw.window) }),
    cursor: text(cursor),
  }).catch(() => null);
}

/** A page of rejected and warned events, or null when it cannot be read. */
export async function loadRejectedEvents(
  siteId: string,
  environment: string | null,
  outcome: string | null,
  cursor: string | null,
): Promise<RejectedEventPage | null> {
  const only = outcome === "rejected" || outcome === "warned" ? outcome : null;
  return getRejectedEvents(String(siteId), { environment: text(environment), outcome: only, cursor: text(cursor) }).catch(
    () => null,
  );
}
