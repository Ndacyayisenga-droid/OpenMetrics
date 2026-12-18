/** Date helpers for query parameters. Dates are YYYY-MM-DD in UTC. */

export const isoDate = (date: Date) => date.toISOString().slice(0, 10);

export function addDays(date: Date, days: number): Date {
  const result = new Date(date);
  result.setUTCDate(result.getUTCDate() + days);
  return result;
}

/** The first day of the month `monthsBack` months before the month of `date`. */
export function startOfMonth(date: Date, monthsBack = 0): Date {
  return new Date(Date.UTC(date.getUTCFullYear(), date.getUTCMonth() - monthsBack, 1));
}

/** The date `days` days before `date` (YYYY-MM-DD in, YYYY-MM-DD out). */
export const shiftDate = (date: string, days: number) => isoDate(addDays(new Date(`${date}T00:00:00Z`), days));

/** The date in `timezone` at `now` (YYYY-MM-DD). Throws a RangeError for an unknown timezone. */
export function dateIn(timezone: string, now = new Date()): string {
  const parts = new Intl.DateTimeFormat("en-US", { timeZone: timezone, year: "numeric", month: "2-digit", day: "2-digit" })
    .formatToParts(now)
    .reduce<Record<string, string>>((all, { type, value }) => ({ ...all, [type]: value }), {});
  return `${parts.year}-${parts.month}-${parts.day}`;
}

/** The number of dates from `from` to `to`, both included (YYYY-MM-DD). */
export const daysIncluded = (from: string, to: string) => Math.round((Date.parse(to) - Date.parse(from)) / 86_400_000) + 1;
