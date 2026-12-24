// node --test tools/load/report.test.mjs: the load test's report from k6 summaries and docker stats.

import assert from "node:assert/strict";
import { mkdtempSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { test } from "node:test";
import { report, topContainers } from "./report.mjs";

const stats = [
  "openmetrics-prod-blue-backend-1\t182.50%\t612MiB / 1.5GiB",
  "openmetrics-prod-caddy-1\t40.10%\t60MiB / 256MiB",
  "openmetrics-prod-clickhouse-1\t95.00%\t900MiB / 3GiB",
  "openmetrics-prod-postgres-1\t3.00%\t80MiB / 1GiB",
].join("\n");

test("names the busiest containers by CPU", () => {
  assert.equal(topContainers(stats), "backend 183 % (612MiB), clickhouse 95 % (900MiB), caddy 40 % (60MiB)");
});

test("one row per step, sorted by rate, with latencies, failures and drops", () => {
  const dir = mkdtempSync(join(tmpdir(), "load-report-"));
  const ingest = (rate, achieved, p95, passRate, dropped) => ({
    kind: "ingest",
    rate,
    data: { metrics: {
      http_reqs: { values: { rate: achieved } },
      http_req_duration: { values: { med: 4, "p(95)": p95, "p(99)": p95 * 2 } },
      checks: { values: { rate: passRate } },
      dropped_iterations: { values: { count: dropped } },
      ...(passRate < 1 ? { "ingest_answers{status:503}": { values: { count: 120 } }, "ingest_answers{status:202}": { values: { count: 9000 } } } : {}),
    } },
  });
  writeFileSync(join(dir, "ingest-1000.json"), JSON.stringify(ingest(1000, 998.6, 12.4, 1, 0)));
  writeFileSync(join(dir, "ingest-4000.json"), JSON.stringify(ingest(4000, 2710, 950, 0.97, 4211)));
  writeFileSync(join(dir, "ingest-4000.stats"), stats);
  writeFileSync(join(dir, "dashboard-2.json"), JSON.stringify({
    kind: "dashboard",
    rate: 2,
    range: "30d",
    data: { metrics: {
      iterations: { values: { rate: 1.99 } },
      view_duration: { values: { med: 180, "p(95)": 420 } },
      http_req_duration: { values: { "p(95)": 390 } },
      checks: { values: { rate: 1 } },
    } },
  }));
  writeFileSync(join(dir, "totals.json"), JSON.stringify({ stored_tracked_events: 123, seed_events: 3000000, step_seconds: 60 }));

  const text = report(dir);
  const lines = text.split("\n");
  const first = lines.findIndex((line) => line.startsWith("| 1000 "));
  assert.ok(first > 0 && lines[first + 1].startsWith("| 4000 "), "sorted by rate");
  assert.equal(lines[first], "| 1000 | 999 | 4 ms | 12 ms | 25 ms | 0.00 % | 0 | – |");
  assert.equal(lines[first + 1], "| 4000 | 2710 | 4 ms | 950 ms | 1900 ms | 3.00 % (503: 120) | 4211 | backend 183 % (612MiB), clickhouse 95 % (900MiB), caddy 40 % (60MiB) |");
  assert.match(text, /\| 2 \| 1\.99 \| 180 ms \| 420 ms \| 390 ms \| 0\.00 % \| 0 \| – \|/);
  assert.match(text, /Events stored from the ingest steps: 123\./);
  assert.match(text, /History: 3000000 events over 30 days\. Each step: 60 s\./);
});

test("the short run's check fails on failed requests, missing steps and lost events", async () => {
  const { problems } = await import("./check.mjs");
  const dir = mkdtempSync(join(tmpdir(), "load-check-"));
  const step = (passRate, accepted) => JSON.stringify({ data: { metrics: {
    iterations: { values: { count: 100 } }, checks: { values: { rate: passRate } },
    ...(accepted === undefined ? {} : { events_accepted: { values: { count: accepted } } }),
  } } });
  writeFileSync(join(dir, "ingest-100.json"), step(1, 100));
  writeFileSync(join(dir, "totals.json"), JSON.stringify({ stored_tracked_events: 100 }));
  assert.deepEqual(problems(dir), ["no dashboard step ran"]);

  writeFileSync(join(dir, "dashboard-1.json"), step(1));
  assert.deepEqual(problems(dir), []);

  writeFileSync(join(dir, "dashboard-1.json"), step(0.95));
  writeFileSync(join(dir, "totals.json"), JSON.stringify({ stored_tracked_events: 98 }));
  assert.deepEqual(problems(dir), ["dashboard-1.json: 5.00 % failed", "100 events accepted, 98 stored"]);
});
