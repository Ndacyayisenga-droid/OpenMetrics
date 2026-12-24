import { cache } from "react";
import { ApiError } from "@openmetrics/api-client";
import { getDataSource } from "@/lib/data/source";
import type { SavedSegment } from "@/lib/data/types";
import { validFilters } from "@/lib/filters";

/**
 * The site's saved segments for the filter bar, sorted by name. Cached per request. A list the backend cannot read
 * (a server error) shows as no segments instead of failing the page, which can do without them; other failures, such
 * as an expired session, still fail it. A segment whose filters this version cannot apply is left out.
 */
export const getSegments = cache(async (siteId: string | undefined): Promise<SavedSegment[]> => {
  if (!siteId) return [];
  let segments;
  try {
    segments = await (await getDataSource()).listSegments(siteId);
  } catch (error) {
    if (error instanceof ApiError && error.status >= 500) return [];
    throw error;
  }
  return segments.flatMap((segment) => {
    const filters = validFilters(segment.filters);
    return filters.length ? [{ id: segment.id, name: segment.name, filters, deletable: segment.deletable }] : [];
  });
});
