// node tools/load/check.mjs <results-dir>: fails unless the load test's steps worked (tools/load/README.md). Used on
// the short run of pull requests, whose rates are far below the capacity: every ingest step must have every request
// accepted and every event stored, and every dashboard step every view answered. Exits 1 with the reasons.

import { readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { pathToFileURL } from "node:url";

export function problems(dir) {
  const files = readdirSync(dir);
  const read = (file) => JSON.parse(readFileSync(join(dir, file), "utf8"));
  const found = [];
  let accepted = 0;
  for (const kind of ["ingest", "dashboard"]) {
    const steps = files.filter((file) => file.startsWith(`${kind}-`) && file.endsWith(".json"));
    if (steps.length === 0) found.push(`no ${kind} step ran`);
    for (const file of steps) {
      const { metrics } = read(file).data;
      if (!metrics.iterations?.values.count) found.push(`${file}: no requests`);
      if ((metrics.checks?.values.rate ?? 0) < 1) found.push(`${file}: ${(100 * (1 - (metrics.checks?.values.rate ?? 0))).toFixed(2)} % failed`);
      if (kind === "ingest") accepted += metrics.events_accepted?.values.count ?? 0;
    }
  }
  const totals = files.includes("totals.json") ? read("totals.json") : {};
  if (accepted > 0 && totals.stored_tracked_events !== accepted) {
    found.push(`${accepted} events accepted, ${totals.stored_tracked_events} stored`);
  }
  return found;
}

if (import.meta.url === pathToFileURL(process.argv[1] ?? "").href) {
  const found = problems(process.argv[2] ?? "load-results");
  for (const problem of found) console.error(`✖ ${problem}`);
  process.exit(found.length > 0 ? 1 : 0);
}
