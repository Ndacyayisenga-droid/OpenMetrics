/**
 * The public documentation site (docs-site/, docs/docs-site.md). There is one for every environment, so the address is
 * fixed; the app links to it instead of keeping its own copy of the pages. Imported by next.config.ts, so it stays free
 * of path aliases and server-only modules.
 */
export const DOCS_URL = "https://docs.open-metrics.com";

/** The documentation page at `path` (for example `/integrate/proxy/#check`); without one, the home page. */
export function docsUrl(path = "/"): string {
  return `${DOCS_URL}${path.startsWith("/") ? path : `/${path}`}`;
}

/** The pages of the documentation the app links to, by what they explain. */
export const DOCS = {
  home: "/",
  website: "/integrate/website/",
  snippet: "/integrate/website/#snippet",
  singlePageApps: "/integrate/website/#single-page-apps",
  contentSecurityPolicy: "/integrate/website/#content-security-policy",
  frameworks: "/integrate/frameworks/",
  server: "/integrate/server/",
  proxy: "/integrate/proxy/",
  proxyCheck: "/integrate/proxy/#check",
  debug: "/developers/debugging/#debug",
  statsApi: "/developers/stats-api/",
  statsApiEndpoints: "/developers/stats-api/#endpoints",
  privacy: "/privacy/",
  deletion: "/data/guarantees/#deletion",
  retention: "/data/guarantees/#retention",
  kept: "/data/guarantees/#kept",
  supportAccess: "/support/#access",
} as const;

/**
 * Where the app's former documentation pages (`/docs/...`) went, for links and bookmarks that still use them
 * (next.config.ts). The metric glossary stays in the app.
 */
export const DOCS_REDIRECTS: ReadonlyArray<{ source: string; destination: string }> = [
  { source: "/docs", destination: docsUrl(DOCS.home) },
  { source: "/docs/installation", destination: docsUrl(DOCS.website) },
  { source: "/docs/proxy", destination: docsUrl(DOCS.proxy) },
  { source: "/docs/stats-api", destination: docsUrl(DOCS.statsApi) },
  { source: "/docs/privacy", destination: docsUrl(DOCS.privacy) },
  { source: "/docs/guarantees", destination: docsUrl("/data/guarantees/") },
  { source: "/docs/support", destination: docsUrl("/support/") },
  { source: "/docs/glossary", destination: "/glossary" },
  { source: "/docs/:path*", destination: docsUrl(DOCS.home) },
];
