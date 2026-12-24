#!/usr/bin/env node
// Prints the INSERT statements of the benchmark's synthetic month of events (ordering-key.mjs: a large, a medium and
// a small site among 200 background tenants) for the `events` table, as JSON:
// {"today": "YYYY-MM-DD", "sites": {"large": "<uuid>", …}, "statements": ["INSERT …", …]}.
// Used by the query budget benchmark (services/backend, QueryBudgetsBenchmark), so both benchmarks share one
// generator. Options: --scale=<factor> (default 1), --today=<YYYY-MM-DD> (default today in UTC).

import { insertEvents, siteId, SITES } from "./ordering-key.mjs";

const option = (name, fallback) => process.argv.find((arg) => arg.startsWith(`--${name}=`))?.split("=")[1] ?? fallback;
const scale = Number(option("scale", "1"));
const today = option("today", new Date().toISOString().slice(0, 10));
if (!(scale > 0) || !/^\d{4}-\d{2}-\d{2}$/.test(today)) {
  console.error("✖ --scale must be positive and --today a date (YYYY-MM-DD).");
  process.exit(1);
}

const statements = SITES.flatMap((site) =>
  Array.from({ length: site.count }, (_, index) => insertEvents("events", site, index, scale, today)));
const sites = Object.fromEntries(SITES.filter((site) => site.count === 1).map((site) => [site.size, siteId(site.size)]));
process.stdout.write(`${JSON.stringify({ today, sites, statements })}\n`);
