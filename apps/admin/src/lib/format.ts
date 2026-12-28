/** Formatting for the console: dates in UTC, so every staff member reads the same. */

export function formatDate(iso: string): string {
  return iso.slice(0, 10);
}

export function formatDateTime(iso: string): string {
  return `${iso.slice(0, 10)} ${iso.slice(11, 16)} UTC`;
}

export function formatQuantity(quantity: number | null): string {
  return quantity === null ? "no limit" : quantity.toLocaleString("en-US");
}

/** A feature or code name for reading: `non_production_events` → `non production events`. */
export function humanize(name: string): string {
  return name.replaceAll("_", " ");
}

/** The first day after `days` days from today (UTC), for an override's default end. */
export function daysAhead(days: number, now = new Date()): string {
  const day = new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), now.getUTCDate() + days));
  return day.toISOString().slice(0, 10);
}
