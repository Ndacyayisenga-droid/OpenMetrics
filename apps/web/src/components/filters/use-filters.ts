"use client";

import { useQueryState } from "nuqs";
import { usePageTransition } from "@/components/layout/PageTransition";
import { MAX_FILTERS, formatFilter, parseFilter, validFilters, type Filter } from "@/lib/filters";
import { filterParser } from "@/lib/search-params";

/**
 * The URL's filters, and functions that change them. A change reloads the page's data in a transition, as the range
 * picker's does.
 */
export function useFilters() {
  const [texts, setTexts] = useQueryState("filter", filterParser.withDefault([]));
  const startTransition = usePageTransition();
  const current = validFilters(texts);
  const update = (next: string[]) => void setTexts(next.length ? next : null, { startTransition });

  return {
    /** The filters the stats API accepts, as their `filter` parameters. */
    texts: current,
    filters: current.map((text) => parseFilter(text) as Filter),
    full: current.length >= MAX_FILTERS,
    /** Adds a filter, unless it is there already or there are {@link MAX_FILTERS}. */
    add(filter: Filter) {
      const text = formatFilter(filter);
      if (current.includes(text) || current.length >= MAX_FILTERS) return;
      update([...current, text]);
    },
    /**
     * Filters by one value of a dimension: replaces an "is" filter on the same dimension, as clicking another row
     * of a breakdown means another value, not both.
     */
    select(dimension: Filter["dimension"], value: string) {
      const others = current.filter((text) => {
        const filter = parseFilter(text);
        return !(filter?.dimension === dimension && filter.operator === "is");
      });
      const text = formatFilter({ dimension, operator: "is", value });
      if (others.length >= MAX_FILTERS) return;
      update([...others, text]);
    },
    /** Replaces every filter, for example with those of a saved segment; invalid ones are left out. */
    replace(next: readonly string[]) {
      update(validFilters(next));
    },
    remove(text: string) {
      update(current.filter((other) => other !== text));
    },
    clear() {
      update([]);
    },
  };
}
