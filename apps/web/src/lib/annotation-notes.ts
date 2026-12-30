import type { ChartAnnotation } from "@/lib/data/types";

/**
 * The texts of the annotations at each point of a chart, by the point's index: a day's annotations on its point, or on
 * its first hour for hourly points, so each marks its day once. A point's day is the first 10 characters of its
 * `date` (YYYY-MM-DD, or YYYY-MM-DDTHH:mm for an hour).
 */
export function notesByPoint(
  points: readonly { date: string }[],
  annotations: readonly ChartAnnotation[],
): Map<number, string[]> {
  const notes = new Map<number, string[]>();
  const firstOfDay = new Map<string, number>();
  points.forEach((point, index) => {
    const day = point.date.slice(0, 10);
    if (!firstOfDay.has(day)) firstOfDay.set(day, index);
  });
  for (const annotation of annotations) {
    const index = firstOfDay.get(annotation.date);
    if (index !== undefined) notes.set(index, [...(notes.get(index) ?? []), annotation.text]);
  }
  return notes;
}
