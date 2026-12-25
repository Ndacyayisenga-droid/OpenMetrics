import { withSite } from "@/lib/search-params";

/** A link within the Event Schemas pages that keeps the selected site, with further query parameters. */
export function schemaHref(path: string, siteId: string, query: Record<string, string> = {}): string {
  const href = withSite(path, siteId);
  const extra = new URLSearchParams(query).toString();
  if (!extra) return href;
  return `${href}${href.includes("?") ? "&" : "?"}${extra}`;
}
