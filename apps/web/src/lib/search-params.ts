import { createLoader, parseAsString } from "nuqs/server";

// URL state shared by server and client components (docs/ARCHITECTURE.md, section 5.7).

/**
 * `?site=<id>`: the selected site. Changing it reloads the page's server data (`shallow: false`), so
 * every page shows the new site.
 */
export const siteParser = parseAsString.withOptions({ shallow: false });

/** Reads `?site=` from a page's `searchParams`. */
export const loadSiteParam = createLoader({ site: siteParser });

/** `href` with the selected site kept, so navigating does not lose it. */
export function withSite(href: string, site: string | null): string {
  return site ? `${href}?${new URLSearchParams({ site })}` : href;
}
