import type { ExplorerEvent } from "@/lib/data/types";

// The Event Explorer's filters beyond the event name (contracts/openapi.yaml, `listEvents` and `streamEvents`): the
// page path, the country, one property and, for the list only, how far back it goes. They are checked here with the
// contract's rules, so an invalid value from a link is dropped instead of failing the page.

/** How far back the list goes, by receive time. */
export const EXPLORER_WINDOWS = ["1h", "24h", "7d"] as const;

export type ExplorerWindow = (typeof EXPLORER_WINDOWS)[number];

export interface ExplorerFilters {
  /** Only events whose page path contains this, ignoring case. */
  path: string | null;
  /** Only events from this country code. */
  country: string | null;
  /** Only events with this property value, as `name:value`. */
  property: string | null;
  /** How far back the list goes; the stream has no window. */
  window: ExplorerWindow;
}

export const NO_FILTERS: ExplorerFilters = { path: null, country: null, property: null, window: "7d" };

const COUNTRY = /^[A-Z]{2}$/;
const PROPERTY = /^[^:]{1,255}:[\s\S]+$/;
/** A number as the tracking protocol sends it; only such a value matches a number property. */
const NUMBER = /^-?(0|[1-9][0-9]*)(\.[0-9]+)?([eE][+-]?[0-9]+)?$/;

/** The valid filters among raw values (a link's query, a form); invalid or empty ones are left out. */
export function toExplorerFilters(raw: {
  path?: string | null;
  country?: string | null;
  property?: string | null;
  window?: string | null;
}): ExplorerFilters {
  const path = raw.path?.trim() ?? "";
  const country = raw.country?.trim().toUpperCase() ?? "";
  const property = raw.property?.trim() ?? "";
  return {
    path: path && path.length <= 2048 ? path : null,
    country: COUNTRY.test(country) ? country : null,
    property: property.length >= 3 && property.length <= 512 && PROPERTY.test(property) ? property : null,
    window: (EXPLORER_WINDOWS as readonly string[]).includes(raw.window ?? "") ? (raw.window as ExplorerWindow) : "7d",
  };
}

/** Whether any filter narrows the events, the window included. */
export function hasFilters(filters: ExplorerFilters): boolean {
  return filters.path !== null || filters.country !== null || filters.property !== null || filters.window !== "7d";
}

/** The filters as the API's query parameters; the window only for the list. */
export function filterQuery(filters: ExplorerFilters, { window }: { window: boolean }): Record<string, string> {
  return {
    ...(filters.path ? { path: filters.path } : {}),
    ...(filters.country ? { country: filters.country } : {}),
    ...(filters.property ? { property: filters.property } : {}),
    ...(window && filters.window !== "7d" ? { window: filters.window } : {}),
  };
}

/**
 * Whether an event matches the path, country and property, as the backend decides it (`ExplorerFilter`): a string
 * property equal to the value, an array containing it, a number equal to it, or a boolean `true` or `false`.
 */
export function matchesFilters(event: ExplorerEvent, filters: ExplorerFilters): boolean {
  if (filters.path && !event.page.path.toLowerCase().includes(filters.path.toLowerCase())) return false;
  if (filters.country && event.country !== filters.country) return false;
  if (!filters.property) return true;
  const colon = filters.property.indexOf(":");
  const value = filters.property.slice(colon + 1);
  const stored = event.properties[filters.property.slice(0, colon)];
  if (typeof stored === "string") return stored === value;
  if (Array.isArray(stored)) return stored.some((item) => String(item) === value);
  if (typeof stored === "boolean") return String(stored) === value;
  if (typeof stored === "number") return NUMBER.test(value) && Number(value) === stored;
  return false;
}
