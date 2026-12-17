import type { Schemas } from "@openmetrics/api-client";
import { backendUrl } from "@/lib/api/backend";

/** Where the snippet loads the tracking script from, and where the script sends events. */
export interface SnippetConfig {
  scriptUrl: string;
  /** The ingest origin, as `data-api`; without it the script sends to the origin it was loaded from. */
  apiUrl?: string;
}

export interface TrackingSnippet {
  id: string;
  label: string;
  code: string;
}

/**
 * The snippet settings, read on the server at request time:
 * - `TRACKER_SCRIPT_URL`: the tracking script, by default `/om.js` of this web app (`AUTH_URL`, or
 *   `http://localhost:3000`), which serves it until it moves to a CDN (#76).
 * - `TRACKING_API_URL`: the public origin of ingest (the backend). Development falls back to the local backend;
 *   in production the snippet has no `data-api` without it, because `BACKEND_URL` may be an internal address.
 */
export function snippetConfig(env: Record<string, string | undefined> = process.env): SnippetConfig {
  const scriptUrl = env.TRACKER_SCRIPT_URL || `${(env.AUTH_URL || "http://localhost:3000").replace(/\/+$/, "")}/om.js`;
  const apiUrl = env.TRACKING_API_URL || (env.NODE_ENV === "production" ? undefined : backendUrl(env));
  return { scriptUrl, apiUrl: apiUrl?.replace(/\/+$/, "") };
}

/** The production tracking key of a site: the one its snippet carries. */
export function productionKey(keys: readonly Schemas["TrackingKey"][]): string | undefined {
  return keys.find((key) => key.environment === "production")?.key;
}

/** The tracking snippet with the site's key, for plain HTML and the common frameworks. */
export function trackingSnippets(key: string, { scriptUrl, apiUrl }: SnippetConfig): TrackingSnippet[] {
  const attributes = [`src="${scriptUrl}"`, `data-key="${key}"`, ...(apiUrl ? [`data-api="${apiUrl}"`] : [])];
  // The script finds its settings on its own element (document.currentScript), also when it is added later.
  const insert = [
    'const s = document.createElement("script");',
    "s.defer = true;",
    `s.src = "${scriptUrl}";`,
    `s.dataset.key = "${key}";`,
    ...(apiUrl ? [`s.dataset.api = "${apiUrl}";`] : []),
    "document.head.appendChild(s);",
  ];
  const indent = (lines: string[], by: string) => lines.map((line) => by + line).join("\n");
  return [
    { id: "html", label: "HTML", code: `<script defer\n${indent(attributes, "  ")}>\n</script>` },
    {
      id: "react",
      label: "React",
      code: `import { useEffect } from "react";\n\nexport function Analytics() {\n  useEffect(() => {\n${indent(insert, "    ")}\n  }, []);\n  return null;\n}`,
    },
    {
      id: "next",
      label: "Next.js",
      code: `import Script from "next/script";\n\n<Script\n  strategy="afterInteractive"\n${indent(attributes, "  ")}\n/>`,
    },
    { id: "vue", label: "Vue", code: `// main.ts\n${insert.join("\n")}` },
    {
      id: "wordpress",
      label: "WordPress",
      code: `// functions.php\nadd_action('wp_head', function () {\n  echo '<script defer ${attributes.join(" ")}></script>';\n});`,
    },
  ];
}
