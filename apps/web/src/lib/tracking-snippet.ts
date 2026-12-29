import type { Schemas } from "@openmetrics/api-client";
import latestRelease from "@openmetrics/tracker/releases/latest.json";
import { backendUrl } from "@/lib/api/backend";

/** Where the snippet loads the tracking script from, and where the script sends events. */
export interface SnippetConfig {
  scriptUrl: string;
  /** The Subresource Integrity value of the script, so a browser runs only the exact release. */
  integrity?: string;
  /** The ingest origin, as `data-api`; without it the script sends to the origin it was loaded from. */
  apiUrl?: string;
}

/** A released tracker build (packages/tracker/releases). */
export interface TrackerRelease {
  file: string;
  integrity: string;
}

/** releases/latest.json: the latest release and its debug build (T9, `om.debug.<hash>.js`). */
export interface LatestRelease extends TrackerRelease {
  debug: TrackerRelease;
}

export interface TrackingSnippet {
  id: string;
  label: string;
  code: string;
}

/**
 * The snippet settings, read on the server at request time. The script is the latest tracker release, at
 * `/s/om.<hash>.js` (served by this web app, apps/web/scripts/tracker.mjs), with its integrity hash.
 * - `TRACKER_CDN_URL`: the origin of a pull CDN in front of this web app (docs/production.md, "Tracker CDN"). Without
 *   it the script comes from this web app itself (`AUTH_URL`, or `http://localhost:3000`).
 * - `TRACKING_API_URL`: the public origin of ingest (the backend). Development falls back to the local backend. In
 *   production, without it, the script sends to the origin it was loaded from, which Caddy routes to ingest; with a
 *   CDN that origin is the CDN, so the snippet names this web app's origin instead. `BACKEND_URL` is never used in
 *   production, because it may be an internal address.
 */
export function snippetConfig(
  env: Record<string, string | undefined> = process.env,
  release: TrackerRelease = latestRelease,
): SnippetConfig {
  const trim = (url: string) => url.replace(/\/+$/, "");
  const appOrigin = trim(env.AUTH_URL || "http://localhost:3000");
  const cdn = env.TRACKER_CDN_URL ? trim(env.TRACKER_CDN_URL) : undefined;
  const apiUrl = env.TRACKING_API_URL || (env.NODE_ENV === "production" ? (cdn ? appOrigin : undefined) : backendUrl(env));
  return { scriptUrl: `${cdn ?? appOrigin}/s/${release.file}`, integrity: release.integrity, apiUrl: apiUrl && trim(apiUrl) };
}

/**
 * The public address of the backend's API for servers, as the Stats API reference shows it: `TRACKING_API_URL` when the
 * backend has its own origin, otherwise this web app's origin in production (Caddy routes the Stats API's requests
 * with a secret key to the backend, deploy/caddy/Caddyfile) and the local backend in development.
 */
export function publicApiUrl(env: Record<string, string | undefined> = process.env): string {
  const trim = (url: string) => url.replace(/\/+$/, "");
  if (env.TRACKING_API_URL) return trim(env.TRACKING_API_URL);
  return trim(env.NODE_ENV === "production" ? env.AUTH_URL || "http://localhost:3000" : backendUrl(env));
}

/** The production tracking key of a site: the one its snippet carries. */
export function productionKey(keys: readonly Schemas["TrackingKey"][]): string | undefined {
  return keys.find((key) => key.environment === "production")?.key;
}

/** What a site's settings add to its snippet. */
export interface SnippetOptions {
  /** The site honours Do-Not-Track and Global Privacy Control (`respect_dnt`): the script gets `data-dnt`. */
  dnt?: boolean;
}

/** The tracking snippet with the site's key, for plain HTML and the common frameworks. */
export function trackingSnippets(
  key: string,
  { scriptUrl, integrity, apiUrl }: SnippetConfig,
  { dnt }: SnippetOptions = {},
): TrackingSnippet[] {
  // HTML attribute names; JSX (Next.js) spells crossorigin as crossOrigin.
  const attributes = (crossorigin: string) => [
    `src="${scriptUrl}"`,
    ...(integrity ? [`integrity="${integrity}"`, `${crossorigin}="anonymous"`] : []),
    `data-key="${key}"`,
    ...(apiUrl ? [`data-api="${apiUrl}"`] : []),
    ...(dnt ? ['data-dnt=""'] : []),
  ];
  // The script finds its settings on its own element (document.currentScript), also when it is added later.
  const insert = [
    'const s = document.createElement("script");',
    "s.defer = true;",
    `s.src = "${scriptUrl}";`,
    ...(integrity ? [`s.integrity = "${integrity}";`, 's.crossOrigin = "anonymous";'] : []),
    `s.dataset.key = "${key}";`,
    ...(apiUrl ? [`s.dataset.api = "${apiUrl}";`] : []),
    ...(dnt ? ['s.dataset.dnt = "";'] : []),
    "document.head.appendChild(s);",
  ];
  const indent = (lines: string[], by: string) => lines.map((line) => by + line).join("\n");
  return [
    { id: "html", label: "HTML", code: `<script defer\n${indent(attributes("crossorigin"), "  ")}>\n</script>` },
    {
      id: "react",
      label: "React",
      code: `import { useEffect } from "react";\n\nexport function Analytics() {\n  useEffect(() => {\n${indent(insert, "    ")}\n  }, []);\n  return null;\n}`,
    },
    {
      id: "next",
      label: "Next.js",
      code: `import Script from "next/script";\n\n<Script\n  strategy="afterInteractive"\n${indent(attributes("crossOrigin"), "  ")}\n/>`,
    },
    { id: "vue", label: "Vue", code: `// main.ts\n${insert.join("\n")}` },
    {
      id: "wordpress",
      label: "WordPress",
      code: `// functions.php\nadd_action('wp_head', function () {\n  echo '<script defer ${attributes("crossorigin").join(" ")}></script>';\n});`,
    },
  ];
}

/**
 * The HTML snippet of the latest release's debug build, which prints every event it sends and ingest's answer, with the
 * reason code of a rejected one, to the browser console. Replaces the regular snippet while debugging.
 */
export function debugSnippet(
  key: string,
  env: Record<string, string | undefined> = process.env,
  release: LatestRelease = latestRelease,
): string {
  return trackingSnippets(key, snippetConfig(env, release.debug))[0]!.code;
}

/** The path prefix on the website's own domain that the first-party proxy guide uses. */
export const PROXY_PREFIX = "/m";

/** What a first-party proxy (T8, documentation site: integrate/proxy) forwards to, and the snippet that loads the script through it. */
export interface ProxySetup {
  /** The origin that serves `/s/<file>`. */
  scriptOrigin: string;
  /** The origin that serves `/t/v1/events`. */
  ingestOrigin: string;
  /** The tracking snippet with `src` and `data-api` on the website's own domain, under {@link PROXY_PREFIX}. */
  snippet: string;
}

/**
 * The first-party proxy's targets: the script's origin, and ingest's (`data-api`, or the script's origin when the
 * snippet sends to it), as {@link snippetConfig} reads them.
 */
export function proxySetup(
  key: string,
  env: Record<string, string | undefined> = process.env,
  release: TrackerRelease = latestRelease,
): ProxySetup {
  const { scriptUrl, integrity, apiUrl } = snippetConfig(env, release);
  const scriptOrigin = new URL(scriptUrl).origin;
  const snippet = trackingSnippets(key, { scriptUrl: `${PROXY_PREFIX}/s/${release.file}`, integrity, apiUrl: PROXY_PREFIX })[0]!.code;
  return { scriptOrigin, ingestOrigin: apiUrl ? new URL(apiUrl).origin : scriptOrigin, snippet };
}

/** Where the npm packages send events: the snippet's `data-api`, or the script's origin when the snippet has none. */
export function packageApiUrl(env: Record<string, string | undefined> = process.env, release: TrackerRelease = latestRelease): string {
  const { scriptUrl, apiUrl } = snippetConfig(env, release);
  return apiUrl ?? new URL(scriptUrl).origin;
}

/** Installing the npm packages for browsers (D8): `@openmetrics/next`, `@openmetrics/react`, `@openmetrics/vue` and `@openmetrics/tracker`. */
export function packageSnippets(key: string, api: string): TrackingSnippet[] {
  return [
    {
      id: "npm-next",
      label: "Next.js",
      code: `npm install @openmetrics/next

// app/layout.tsx (or pages/_app.tsx)
import { OpenMetrics } from "@openmetrics/next";

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="en">
      <body>
        {children}
        <OpenMetrics trackingKey="${key}" api="${api}" />
      </body>
    </html>
  );
}`,
    },
    {
      id: "npm-react",
      label: "React",
      code: `npm install @openmetrics/react

import { OpenMetricsProvider, useTrack } from "@openmetrics/react";

createRoot(document.getElementById("root")!).render(
  <OpenMetricsProvider trackingKey="${key}" api="${api}">
    <App />
  </OpenMetricsProvider>,
);

// In a component: const track = useTrack(); track("signup", { plan: "pro" });`,
    },
    {
      id: "npm-vue",
      label: "Vue",
      code: `npm install @openmetrics/vue

// main.ts
import { createApp } from "vue";
import { OpenMetrics } from "@openmetrics/vue";

createApp(App).use(router).use(OpenMetrics, { trackingKey: "${key}", api: "${api}" }).mount("#app");

// In a component: const track = useTrack(); track("signup", { plan: "pro" });`,
    },
    {
      id: "npm-tracker",
      label: "JavaScript",
      code: `npm install @openmetrics/tracker

import { init, track } from "@openmetrics/tracker";

init({ key: "${key}", api: "${api}" });
track("signup", { plan: "pro" });`,
    },
  ];
}

/**
 * Sending events from a Node.js server with `@openmetrics/node` (D8, section 7.6): a secret API key with the scope
 * events:write from the environment, the site's tracking key, and the visitor of the request.
 */
export function serverSnippet(key: string, api: string): string {
  return `npm install @openmetrics/node

import { OpenMetrics } from "@openmetrics/node";

const openMetrics = new OpenMetrics({
  apiKey: process.env.OPENMETRICS_API_KEY, // a secret key with events:write
  trackingKey: "${key}",
  api: "${api}",
});

// In a request handler, with the visitor's address and browser, so the event joins their visit:
openMetrics.track("subscription.renewed", { plan: "pro" }, {
  revenue: { amount: "49.99", currency: "EUR" },
  visitor: { ip: request.ip, userAgent: request.headers["user-agent"] },
});

// Before the process stops, send what is still buffered:
process.on("SIGTERM", async () => {
  await openMetrics.shutdown();
  process.exit(0);
});`;
}
