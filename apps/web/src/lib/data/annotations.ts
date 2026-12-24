import { cache } from "react";
import { ApiError } from "@openmetrics/api-client";
import { getDataSource } from "@/lib/data/source";
import type { ChartAnnotation } from "@/lib/data/types";

/**
 * The site's annotations for the traffic chart, sorted by date. Cached per request. A list the backend cannot read (a
 * server error) shows as no annotations instead of failing the page, which can do
 * without them; other failures, such as an expired session, still fail it.
 */
export const getAnnotations = cache(async (siteId: string | undefined): Promise<ChartAnnotation[]> => {
  if (!siteId) return [];
  let annotations;
  try {
    annotations = await (await getDataSource()).listAnnotations(siteId);
  } catch (error) {
    if (error instanceof ApiError && error.status >= 500) return [];
    throw error;
  }
  return annotations.map(({ id, date, text, editable }) => ({ id, date, text, editable }));
});
