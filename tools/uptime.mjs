// node tools/uptime.mjs <origin>: the uptime check of a deployment (docs/operations.md, "Uptime"). Run every five
// minutes by .github/workflows/uptime.yml, which opens an issue while it fails and closes it when it passes again.
//
// The dashboard is up when its sign-in page answers 200. The tracking endpoint is up when it answers a request
// without a tracking key with anything but a server error: 400 or 429 come from the backend, and a 502, 503 or
// 504 from Caddy means the backend is down. Exits 1 when a check fails.

import { appendFileSync } from "node:fs";
import { pathToFileURL } from "node:url";

const TIMEOUT_MS = 10_000;

export const CHECKS = [
  { name: "Dashboard", path: "/login", init: { method: "GET" }, up: (status) => status === 200 },
  {
    name: "Tracking endpoint",
    path: "/t/v1/events",
    init: { method: "POST", headers: { "Content-Type": "text/plain" }, body: "{}" },
    up: (status) => status < 500,
  },
];

/** Runs every check against an origin; never throws. */
export async function check(origin, send = fetch) {
  const base = origin.replace(/\/+$/, "");
  return Promise.all(
    CHECKS.map(async ({ name, path, init, up }) => {
      const url = `${base}${path}`;
      const started = Date.now();
      try {
        const response = await send(url, { ...init, redirect: "manual", signal: AbortSignal.timeout(TIMEOUT_MS) });
        await response.body?.cancel();
        return { name, url, up: up(response.status), detail: `HTTP ${response.status}`, ms: Date.now() - started };
      } catch (error) {
        return { name, url, up: false, detail: error?.name === "TimeoutError" ? "no answer in 10 s" : String(error?.cause ?? error), ms: Date.now() - started };
      }
    }),
  );
}

/** A Markdown table of the results, for the job summary and the issue. */
export function report(results) {
  return [
    "| Check | URL | Result | Time |",
    "| --- | --- | --- | --- |",
    ...results.map((r) => `| ${r.up ? "✅" : "❌"} ${r.name} | ${r.url} | ${r.detail} | ${r.ms} ms |`),
  ].join("\n");
}

if (import.meta.url === pathToFileURL(process.argv[1] ?? "").href) {
  const origin = process.argv[2];
  if (!origin) {
    console.error("Usage: node tools/uptime.mjs <origin>");
    process.exit(2);
  }
  const results = await check(origin);
  const table = report(results);
  console.log(table);
  if (process.env.GITHUB_STEP_SUMMARY) appendFileSync(process.env.GITHUB_STEP_SUMMARY, `${table}\n`);
  process.exit(results.every((r) => r.up) ? 0 : 1);
}
