#!/usr/bin/env node
// `pnpm benchmark:ordering-key`: benchmarks the ordering key of the ClickHouse `events` table against the
// alternatives of docs/ARCHITECTURE.md section 8.3, for ADR 019. See tools/benchmark/README.md.
//
// It starts its own ClickHouse container (the image of deploy/docker-compose.yml, on 127.0.0.1:18123), creates one
// `events` table per variant from the migration, generates a month of synthetic events for a large, a medium and a
// small site among background tenants, copies them into every variant, and runs the query workload several times
// per variant and site. Durations, rows and bytes read and selected marks come from system.query_log. The results
// are written to tools/benchmark/results/ as JSON and Markdown, and the container is removed.
//
// Options: --scale=<factor> (default 1: 100 million events for the large site; 0.01 for a quick check),
// --runs=<n> measured runs per query (default 5, after one warm-up run), --keep (leave the container running),
// --reuse (measure again on the data of a container left running by --keep, without loading it again).
// No dependencies: Node.js built-ins and Docker only.

import { execFileSync } from "node:child_process";
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import http from "node:http";
import { cpus as hostCpus } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { createTable, insertEvents, median, rangeDates, siteId, SITES, table, VARIANTS, WORKLOAD } from "./ordering-key.mjs";

const root = join(dirname(fileURLToPath(import.meta.url)), "..", "..");
const option = (name, fallback) => process.argv.find((arg) => arg.startsWith(`--${name}=`))?.split("=")[1] ?? fallback;
const scale = Number(option("scale", "1"));
const runs = Number(option("runs", "5"));
const reuse = process.argv.includes("--reuse");
const keep = reuse || process.argv.includes("--keep");
if (!(scale > 0) || !(runs >= 1)) {
  console.error("✖ --scale must be positive and --runs at least 1.");
  process.exit(1);
}

const CONTAINER = "openmetrics-benchmark-clickhouse";
const ENDPOINT = "http://127.0.0.1:18123/";
const DATABASE = "benchmark";
const image = readFileSync(join(root, "deploy", "docker-compose.yml"), "utf8")
  .match(/^\s+image: (clickhouse\/clickhouse-server:\S+)$/m)?.[1];
const migration = readFileSync(join(root, "db", "clickhouse", "V2__create_events.sql"), "utf8");
let today = new Date().toISOString().slice(0, 10);
// Tells this run's queries in system.query_log from those of earlier runs on a reused container.
const runId = Date.now();

/** Sends one statement; returns the response text. */
// node:http rather than fetch: loading and merging the large site take longer than fetch waits for an answer.
function clickhouse(sql, parameters = {}) {
  const url = new URL(ENDPOINT);
  url.searchParams.set("database", DATABASE);
  for (const [name, value] of Object.entries(parameters)) url.searchParams.set(`param_${name}`, value);
  return new Promise((resolve, reject) => {
    const request = http.request(url, {
      method: "POST",
      headers: { "X-ClickHouse-User": "benchmark", "X-ClickHouse-Key": "benchmark" },
    }, (response) => {
      let text = "";
      response.setEncoding("utf8").on("data", (chunk) => { text += chunk; }).on("error", reject).on("end", () => {
        if (response.statusCode === 200) resolve(text);
        else reject(new Error(`ClickHouse answered ${response.statusCode}: ${text.slice(0, 500)}`));
      });
    });
    request.on("error", reject).end(sql);
  });
}

const json = async (sql, parameters) => JSON.parse(await clickhouse(`${sql} FORMAT JSON`, parameters)).data;
const machine = () => {
  const info = execFileSync("docker", ["info", "--format", "{{.NCPU}} {{.MemTotal}}"], { encoding: "utf8" });
  const [cpus, memory] = info.trim().split(" ").map(Number);
  return `${hostCpus()[0].model} (Docker VM: ${cpus} CPUs, ${Math.round(memory / 2 ** 30)} GiB)`;
};
const seconds = (start) => Math.round((performance.now() - start) / 100) / 10;

async function startContainer() {
  if (!image) throw new Error("No ClickHouse image in deploy/docker-compose.yml");
  execFileSync("docker", ["rm", "-f", CONTAINER], { stdio: "ignore" });
  execFileSync("docker", ["run", "-d", "--rm", "--name", CONTAINER, "-p", "127.0.0.1:18123:8123",
    "--ulimit", "nofile=262144:262144", "-e", `CLICKHOUSE_DB=${DATABASE}`, "-e", "CLICKHOUSE_USER=benchmark",
    "-e", "CLICKHOUSE_PASSWORD=benchmark", image], { stdio: "ignore" });
  for (let attempt = 0; attempt < 60; attempt++) {
    try {
      await clickhouse("SELECT 1");
      return;
    } catch {
      await new Promise((resolve) => setTimeout(resolve, 1000));
    }
  }
  throw new Error("ClickHouse did not start within a minute");
}

async function load() {
  const loading = [];
  for (const variant of VARIANTS) await clickhouse(createTable(migration, variant, DATABASE));
  const [first, ...others] = VARIANTS.map((variant) => `${DATABASE}.events_${variant.name}`);
  let start = performance.now();
  for (const site of SITES) {
    for (let index = 0; index < site.count; index++) await clickhouse(insertEvents(first, site, index, scale, today));
  }
  console.log(`  generated ${(await json(`SELECT count() AS rows FROM ${first}`))[0].rows} events in ${seconds(start)} s`);
  await clickhouse(`CREATE TABLE ${DATABASE}.loading (variant String, insertSeconds Nullable(Float64),
    optimizeSeconds Float64, today Date, scale Float64) ENGINE = MergeTree ORDER BY variant`);
  for (const [i, target] of [first, ...others].entries()) {
    start = performance.now();
    if (i > 0) await clickhouse(`INSERT INTO ${target} SELECT * FROM ${first}`);
    const copy = i > 0 ? seconds(start) : null;
    start = performance.now();
    await clickhouse(`OPTIMIZE TABLE ${target} FINAL`);
    loading.push({ variant: VARIANTS[i].name, insertSeconds: copy, optimizeSeconds: seconds(start) });
    await clickhouse(`INSERT INTO ${DATABASE}.loading FORMAT JSONEachRow ${JSON.stringify({ ...loading.at(-1), today, scale })}`);
    console.log(`  ${VARIANTS[i].name}: copied in ${copy ?? "-"} s, merged in ${seconds(start)} s`);
  }
  return loading;
}

async function storage() {
  return json(`SELECT replace(table, 'events_', '') AS variant, sum(rows) AS rows,
      sum(bytes_on_disk) AS bytes_on_disk, sum(data_compressed_bytes) AS compressed, count() AS parts
    FROM system.parts WHERE database = '${DATABASE}' AND startsWith(table, 'events_') AND active GROUP BY table ORDER BY table`);
}

/**
 * Runs each query once per variant as a warm-up, then `runs` times more. Within a run the variants take turns, in
 * a rotating order, so caches and background merges favour none of them.
 */
async function measure() {
  const day = rangeDates("7d", today).from;
  for (const size of ["large", "medium", "small"]) {
    for (const query of WORKLOAD) {
      if (query.range === "all sites" && size !== "large") continue;
      const { from, to } = rangeDates(query.range, today);
      for (let run = 0; run <= runs; run++) {
        for (let turn = 0; turn < VARIANTS.length; turn++) {
          const variant = VARIANTS[(run + turn) % VARIANTS.length];
          const comment = JSON.stringify({ runId, variant: variant.name, size, query: query.name, run });
          await clickhouse(`${query.sql} SETTINGS use_query_cache = 0, log_comment = '${comment}' FORMAT Null`,
            { table: `events_${variant.name}`, site: siteId(size), from, to, since: `${today} 23:55:00.000`, day });
        }
      }
    }
    console.log(`  ${size} site: done`);
  }
  await clickhouse("SYSTEM FLUSH LOGS");
  return json(`SELECT JSONExtractString(log_comment, 'variant') AS variant, JSONExtractString(log_comment, 'size') AS size,
      JSONExtractString(log_comment, 'query') AS query, JSONExtractUInt(log_comment, 'run') AS run,
      query_duration_ms AS ms, read_rows, read_bytes, memory_usage, ProfileEvents['SelectedMarks'] AS marks,
      arrayExists((p) -> NOT endsWith(p, '_minmax_count_projection'), projections) AS projection
    FROM system.query_log
    WHERE type = 'QueryFinish' AND log_comment != '' AND JSONExtractUInt(log_comment, 'runId') = ${runId}
      AND JSONExtractUInt(log_comment, 'run') > 0
    ORDER BY variant, size, query, run`);
}

/** The median of each measured value per variant, size and query. */
function summarize(rows) {
  const groups = Map.groupBy(rows, (row) => `${row.variant}|${row.size}|${row.query}`);
  return [...groups.values()].map((group) => ({
    variant: group[0].variant, size: group[0].size, query: group[0].query,
    ms: median(group.map((row) => Number(row.ms))),
    readRows: median(group.map((row) => Number(row.read_rows))),
    readBytes: median(group.map((row) => Number(row.read_bytes))),
    memory: median(group.map((row) => Number(row.memory_usage))),
    marks: median(group.map((row) => Number(row.marks))),
    projection: group.some((row) => Number(row.projection) === 1),
  }));
}

function report(summary, loading, parts, version) {
  const names = VARIANTS.map((variant) => variant.name);
  const sections = [`# ClickHouse ordering-key benchmark, ${today}`, "",
    `ClickHouse ${version} on ${machine()}, scale ${scale}, ${runs} measured runs per query after one `
      + "warm-up (medians). Generated by tools/benchmark/clickhouse-ordering-key.mjs.", ""];
  for (const size of ["large", "medium", "small"]) {
    const queries = WORKLOAD.filter((query) => summary.some((row) => row.size === size && row.query === query.name));
    const cell = (query, variant, format) => {
      const row = summary.find((r) => r.size === size && r.query === query.name && r.variant === variant);
      return row ? format(row) : "-";
    };
    sections.push(`## ${size} site: duration in ms`, "",
      table(["Query", ...names], queries.map((query) => [query.name,
        ...names.map((v) => cell(query, v, (r) => `${r.ms}${r.projection ? " (p)" : ""}`))])), "",
      "(p): the projection was used.", "",
      `## ${size} site: rows read`, "",
      table(["Query", ...names], queries.map((query) => [query.name,
        ...names.map((v) => cell(query, v, (r) => r.readRows.toLocaleString("en-US")))])), "");
  }
  sections.push("## Storage and loading", "", table(["Variant", "Rows", "On disk (MiB)", "Parts", "Copy (s)", "Merge (s)"],
    parts.map((part) => {
      const loaded = loading.find((l) => l.variant === part.variant);
      return [part.variant, Number(part.rows).toLocaleString("en-US"), (Number(part.bytes_on_disk) / 2 ** 20).toFixed(0),
        part.parts, loaded?.insertSeconds ?? "-", loaded?.optimizeSeconds ?? "-"];
    })), "");
  return sections.join("\n");
}

try {
  let loading;
  if (reuse) {
    loading = await json(`SELECT variant, insertSeconds, optimizeSeconds, toString(today) AS today, scale
      FROM ${DATABASE}.loading`).catch(() => []);
    if (loading.length !== VARIANTS.length) throw new Error(`No fully loaded data in ${CONTAINER} to reuse`);
    if (loading[0].scale !== scale) throw new Error(`The data in ${CONTAINER} has scale ${loading[0].scale}`);
    // The dates of the queries are those the data was generated for.
    today = loading[0].today;
    console.log(`Reusing the data of ${today} in ${CONTAINER}…`);
  } else {
    console.log(`Starting ClickHouse (${image}) as ${CONTAINER}…`);
    await startContainer();
    console.log(`Loading data (scale ${scale})…`);
    loading = await load();
  }
  const version = (await json("SELECT version() AS version"))[0].version;
  const parts = await storage();
  console.log(`Running the workload (${runs} runs per query)…`);
  const rows = await measure();
  const summary = summarize(rows);
  const directory = join(root, "tools", "benchmark", "results");
  mkdirSync(directory, { recursive: true });
  const name = `ordering-key-${today}-scale-${scale}`;
  writeFileSync(join(directory, `${name}.json`), `${JSON.stringify({ date: today, clickhouse: version, machine: machine(), scale, runs,
    sites: SITES, variants: VARIANTS, loading, storage: parts, summary }, null, 2)}\n`);
  writeFileSync(join(directory, `${name}.md`), `${report(summary, loading, parts, version)}\n`);
  console.log(`✔ Results in tools/benchmark/results/${name}.md and .json`);
} catch (error) {
  console.error(`✖ ${error.message}`);
  process.exitCode = 1;
} finally {
  if (!keep) execFileSync("docker", ["rm", "-f", CONTAINER], { stdio: "ignore" });
}
