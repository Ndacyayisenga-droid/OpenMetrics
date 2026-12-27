import { PROXY_PREFIX } from "@/lib/tracking-snippet";

// The first-party proxy setups of /docs/proxy (T8, docs/ARCHITECTURE.md section 15.2). Each forwards
// `${PROXY_PREFIX}/s/<file>` to the script's origin and `${PROXY_PREFIX}/t/v1/events` to ingest, with the proxy's
// secret API key in X-OM-Proxy-Key and the visitor's address in X-OM-Client-IP, and without the website's cookies.

/** The environment variable that holds the proxy's secret API key in the examples. */
export const PROXY_KEY_VARIABLE = "OPEN_METRICS_PROXY_KEY";

const P = PROXY_PREFIX;

/** Next.js: a rewrite for the script, and a route handler for events, which can set the headers. */
export function nextConfig(scriptOrigin: string): string {
  return `// next.config.ts
import type { NextConfig } from "next";

const config: NextConfig = {
  async rewrites() {
    return [{ source: "${P}/s/:file", destination: "${scriptOrigin}/s/:file" }];
  },
};

export default config;`;
}

export function nextRoute(ingestOrigin: string): string {
  return `// app${P}/t/v1/events/route.ts
const INGEST = "${ingestOrigin}/t/v1/events";

// Headers of ingest's answer that the script and the debug build read.
const ANSWER_HEADERS = ["content-type", "retry-after", "ratelimit-limit", "ratelimit-remaining", "ratelimit-reset", "x-request-id"];

export async function POST(request: Request) {
  const headers = new Headers({
    "Content-Type": request.headers.get("content-type") ?? "text/plain",
    "X-OM-Proxy-Key": process.env.${PROXY_KEY_VARIABLE}!,
    // The visitor's address as your host states it: x-real-ip on Vercel; behind your own proxy, the header it sets.
    "X-OM-Client-IP": request.headers.get("x-real-ip") ?? "",
  });
  // dnt and sec-gpc: a site that honours Do-Not-Track and Global Privacy Control drops events that carry them.
  for (const name of ["user-agent", "origin", "referer", "dnt", "sec-gpc"]) {
    const value = request.headers.get(name);
    if (value) headers.set(name, value);
  }
  const answer = await fetch(INGEST + new URL(request.url).search, {
    method: "POST",
    headers,
    body: await request.arrayBuffer(),
  });
  const forwarded = new Headers();
  for (const name of ANSWER_HEADERS) {
    const value = answer.headers.get(name);
    if (value) forwarded.set(name, value);
  }
  return new Response(answer.body, { status: answer.status, headers: forwarded });
}`;
}

export function nginx(scriptOrigin: string, ingestOrigin: string): string {
  const scriptHost = new URL(scriptOrigin).host;
  const ingestHost = new URL(ingestOrigin).host;
  return `# In the server block of your website
location ${P}/s/ {
    proxy_pass ${scriptOrigin}/s/;
    proxy_set_header Host ${scriptHost};
    proxy_set_header Cookie "";
    proxy_ssl_server_name on;
}

location = ${P}/t/v1/events {
    proxy_pass ${ingestOrigin}/t/v1/events;
    proxy_set_header Host ${ingestHost};
    proxy_set_header Cookie "";
    proxy_set_header X-OM-Client-IP $remote_addr;
    proxy_set_header X-OM-Proxy-Key "om_sk_…";
    proxy_ssl_server_name on;
}`;
}

export function cloudflareWorker(scriptOrigin: string, ingestOrigin: string): string {
  return `// A Worker on the route www.example.com${P}/*, with the secret ${PROXY_KEY_VARIABLE}
export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname.startsWith("${P}/s/") && request.method === "GET") {
      return fetch("${scriptOrigin}/s/" + url.pathname.slice(${P.length + 3}));
    }
    if (url.pathname === "${P}/t/v1/events" && request.method === "POST") {
      const headers = new Headers(request.headers);
      headers.delete("Cookie");
      headers.set("X-OM-Proxy-Key", env.${PROXY_KEY_VARIABLE});
      headers.set("X-OM-Client-IP", request.headers.get("CF-Connecting-IP") ?? "");
      return fetch("${ingestOrigin}/t/v1/events" + url.search, { method: "POST", headers, body: request.body });
    }
    return new Response("Not found", { status: 404 });
  },
};`;
}
