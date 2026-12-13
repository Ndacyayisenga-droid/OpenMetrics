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
