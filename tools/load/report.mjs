// node tools/load/report.mjs <results-dir>: the load test's results as Markdown (tools/load/README.md), from the k6
// summaries (ingest-<rate>.json, dashboard-<rate>.json), the docker stats taken halfway through each step
// (<step>.stats) and totals.json. Prints to stdout.

import { existsSync, readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { pathToFileURL } from "node:url";

const ms = (value) => (value === undefined ? "–" : `${Math.round(value)} ms`);
const percent = (value) => `${(100 * value).toFixed(2)} %`;

/** The busiest containers of a step: name, CPU (100 % = one core) and memory. */
export function topContainers(stats, count = 3) {
  return stats
    .trim()
    .split("\n")
    .filter(Boolean)
    .map((line) => {
      const [name, cpu, memory] = line.split("\t");
      return { name: name.replace(/^openmetrics-prod-(blue-|green-)?/, "").replace(/-1$/, ""), cpu: parseFloat(cpu), memory: memory.split(" / ")[0] };
    })
    .sort((a, b) => b.cpu - a.cpu)
    .slice(0, count)
    .map((c) => `${c.name} ${Math.round(c.cpu)} % (${c.memory})`)
    .join(", ");
}

/** One table row per step. */
export function row(summary, stats) {
  const m = summary.data.metrics;
  const failed = 1 - (m.checks?.values.rate ?? 0);
  const dropped = m.dropped_iterations?.values.count ?? 0;
  const busiest = stats ? topContainers(stats) : "–";
  if (summary.kind === "ingest") {
    const d = m["http_req_duration{name:ingest}"] ?? m.http_req_duration;
    const answers = Object.entries(m)
      .map(([name, metric]) => [/^ingest_answers\{status:(\d+)\}$/.exec(name)?.[1], metric.values?.count])
      .filter(([status, count]) => status && status !== "202" && count > 0)
      .map(([status, count]) => `${status === "0" ? "no answer" : status}: ${count}`)
      .join(", ");
    return `| ${summary.rate} | ${m.http_reqs.values.rate.toFixed(0)} | ${ms(d.values.med)} | ${ms(d.values["p(95)"])} | ${ms(d.values["p(99)"])} | ${percent(failed)}${answers ? ` (${answers})` : ""} | ${dropped} | ${busiest} |`;
  }
  const v = m.view_duration.values;
  const r = m.http_req_duration.values;
  return `| ${summary.rate} | ${(m.iterations.values.rate).toFixed(2)} | ${ms(v.med)} | ${ms(v["p(95)"])} | ${ms(r["p(95)"])} | ${percent(failed)} | ${dropped} | ${busiest} |`;
}

export function report(dir) {
  const read = (file) => readFileSync(join(dir, file), "utf8");
  const steps = (kind) =>
    readdirSync(dir)
      .filter((file) => file.startsWith(`${kind}-`) && file.endsWith(".json"))
      .map((file) => ({ summary: JSON.parse(read(file)), stats: existsSync(join(dir, file.replace(".json", ".stats"))) ? read(file.replace(".json", ".stats")) : "" }))
      .sort((a, b) => a.summary.rate - b.summary.rate)
      .map(({ summary, stats }) => row(summary, stats));
  const totals = existsSync(join(dir, "totals.json")) ? JSON.parse(read("totals.json")) : {};
  const machine = existsSync(join(dir, "machine.txt")) ? read("machine.txt").trim() : "unknown";
  const ingest = steps("ingest");
  const dashboard = steps("dashboard");
  return [
    `Machine: ${machine}. History: ${totals.seed_events ?? "?"} events over 30 days. Each step: ${totals.step_seconds ?? "?"} s.`,
    "",
    "**Ingestion** (one page view per request, through Caddy over HTTPS)",
    "",
    "| Target req/s | Achieved req/s | Median | p95 | p99 | Not accepted | Dropped (k6 could not keep up) | Busiest containers (CPU, memory) |",
    "| --- | --- | --- | --- | --- | --- | --- | --- |",
    ...ingest,
    "",
    `Events stored from the ingest steps: ${totals.stored_tracked_events ?? "?"}.`,
    "",
    "**Dashboard views** (eight stats requests each, in parallel, against the backend)",
    "",
    "| Target views/s | Achieved views/s | View median | View p95 | Request p95 | Failed views | Dropped | Busiest containers (CPU, memory) |",
    "| --- | --- | --- | --- | --- | --- | --- | --- |",
    ...dashboard,
    "",
  ].join("\n");
}

if (import.meta.url === pathToFileURL(process.argv[1] ?? "").href) {
  console.log(report(process.argv[2] ?? "load-results"));
}
