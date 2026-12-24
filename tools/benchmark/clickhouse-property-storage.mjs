#!/usr/bin/env node
// `pnpm benchmark:property-storage`: benchmarks the typed property maps of the ClickHouse `events` table against the
// ClickHouse `JSON` type, for ADR 009. See tools/benchmark/README.md.
//
// It starts its own ClickHouse container (the image of deploy/docker-compose.yml, on 127.0.0.1:18123), generates a
// month of events with properties for a large, a medium and a small site among 1,000 background tenants (each with
// its own property names), copies them into one table per variant, and runs the property workload several times per
// variant and site. Durations, rows and bytes read come from system.query_log. The results are written to
// tools/benchmark/results/ as JSON and Markdown, and the container is removed.
//
// Options: --scale=<factor> (default 0.25: 500,000 events for the large site, 3 million in all; at 1, 12 million, the
// `json` table does not load within 12 GiB of memory, ADR 009; 0.02 for a quick check), --runs=<n> measured runs per
// query (default 5, after one warm-up run), --keep (leave the container running).
// No dependencies: Node.js built-ins and Docker only.

import { execFileSync } from "node:child_process";
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import http from "node:http";
import { cpus as hostCpus } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { median, rangeDates, table } from "./ordering-key.mjs";
import { copyEvents, createTable, insertEvents, JSON_TEXT, siteId, SITES, tenant, VARIANTS, workload } from "./property-storage.mjs";

const root = join(dirname(fileURLToPath(import.meta.url)), "..", "..");
const option = (name, fallback) => process.argv.find((arg) => arg.startsWith(`--${name}=`))?.split("=")[1] ?? fallback;
const scale = Number(option("scale", "0.25"));
const runs = Number(option("runs", "5"));
const keep = process.argv.includes("--keep");
if (!(scale > 0) || !(runs >= 1)) {
  console.error("✖ --scale must be positive and --runs at least 1.");
  process.exit(1);
}

const CONTAINER = "openmetrics-benchmark-clickhouse";
const ENDPOINT = "http://127.0.0.1:18123/";
const DATABASE = "benchmark";
const SIZES = ["large", "medium", "small"];
const image = readFileSync(join(root, "deploy", "docker-compose.yml"), "utf8")
  .match(/^\s+image: (clickhouse\/clickhouse-server:\S+)$/m)?.[1];
const migration = readFileSync(join(root, "db", "clickhouse", "V2__create_events.sql"), "utf8");
const today = new Date().toISOString().slice(0, 10);
const runId = Date.now();

/** Sends one statement; returns the response text. */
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
const mib = (bytes) => (Number(bytes) / 2 ** 20).toFixed(1);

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

/** Generates the events once into a source table, then copies and merges them into each variant, timing both. */
async function load() {
  const source = `${DATABASE}.events_source`;
  await clickhouse(createTable(migration, "maps", DATABASE).replace(`${DATABASE}.events_maps`, source));
  let start = performance.now();
  let number = 0;
  for (const site of SITES) {
    for (let index = 0; index < site.count; index++) await clickhouse(insertEvents(source, site, number++, scale, today));
  }
  await clickhouse(`ALTER TABLE ${source} ADD COLUMN props_text String DEFAULT ${JSON_TEXT}`);
  await clickhouse(`ALTER TABLE ${source} MATERIALIZE COLUMN props_text SETTINGS mutations_sync = 2`);
  const rows = Number((await json(`SELECT count() AS rows FROM ${source}`))[0].rows);
  console.log(`  generated ${rows.toLocaleString("en-US")} events for ${number} sites in ${seconds(start)} s`);
  const loading = [];
  for (const variant of VARIANTS) {
    const target = `${DATABASE}.events_${variant}`;
    await clickhouse(createTable(migration, variant, DATABASE));
    // Background merges of `json` with the default concurrency exceeded 12 GiB halfway through the tenants, so merges
    // wait until the inserts are done and then run as one OPTIMIZE, for both variants alike.
    await clickhouse(`SYSTEM STOP MERGES ${target}`);
    start = performance.now();
    for (let n = 0; n < number; n++) {
      await clickhouse(copyEvents(source, target, variant, siteId(n))).catch((error) => {
        throw new Error(`Inserting site ${n} into ${variant}: ${error.message}`);
      });
    }
    const insertSeconds = seconds(start);
    await clickhouse(`SYSTEM START MERGES ${target}`);
    start = performance.now();
    await clickhouse(`OPTIMIZE TABLE ${target} FINAL`);
    loading.push({ variant, insertSeconds, optimizeSeconds: seconds(start) });
    console.log(`  ${variant}: inserted in ${insertSeconds} s, merged in ${loading.at(-1).optimizeSeconds} s`);
  }
  await clickhouse(`DROP TABLE ${source}`);
  return { rows, sites: number, loading };
}

/** Disk use per variant: the whole table and the property columns, and for `json` how its paths are stored. */
async function storage() {
  const parts = await json(`SELECT replace(table, 'events_', '') AS variant, sum(rows) AS rows,
      sum(bytes_on_disk) AS bytes_on_disk, count() AS parts
    FROM system.parts WHERE database = '${DATABASE}' AND startsWith(table, 'events_') AND active
    GROUP BY table ORDER BY table`);
  const columns = await json(`SELECT replace(table, 'events_', '') AS variant,
      sum(column_data_compressed_bytes) AS compressed, sum(column_data_uncompressed_bytes) AS uncompressed
    FROM system.parts_columns WHERE database = '${DATABASE}' AND active AND startsWith(table, 'events_')
      AND (startsWith(column, 'props_') OR column = 'props')
    GROUP BY table ORDER BY table`);
  const [paths] = await json(`SELECT uniqExact(path) AS all_paths,
      uniqExactIf(path, dynamic) AS dynamic_paths, uniqExactIf(path, NOT dynamic) AS shared_paths
    FROM (SELECT arrayJoin(arrayConcat(arrayMap(p -> (p, true), JSONDynamicPaths(props)),
        arrayMap(p -> (p, false), JSONSharedDataPaths(props)))) AS entry, entry.1 AS path, entry.2 AS dynamic
      FROM ${DATABASE}.events_json)`);
  await clickhouse("SYSTEM FLUSH LOGS");
  const merges = await json(`SELECT replace(table, 'events_', '') AS variant, max(peak_memory_usage) AS merge_memory
    FROM system.part_log WHERE database = '${DATABASE}' AND startsWith(table, 'events_') AND event_type = 'MergeParts'
    GROUP BY table`);
  return parts.map((part) => ({ ...part, ...columns.find((c) => c.variant === part.variant),
    ...merges.find((m) => m.variant === part.variant),
    ...(part.variant === "json" ? paths : {}) }));
}

/** Where the measured sites' own paths are stored in the `json` table: as dynamic subcolumns or in shared data. */
async function placement() {
  const result = {};
  for (const size of SIZES) {
    const number = tenant(size);
    const [row] = await json(`SELECT
        countIf(arrayExists(p -> startsWith(p, 't${number}_'), JSONDynamicPaths(props))) AS dynamic,
        countIf(arrayExists(p -> startsWith(p, 't${number}_'), JSONSharedDataPaths(props))) AS shared
      FROM ${DATABASE}.events_json WHERE site_id = toUUID('${siteId(number)}')`);
    result[size] = { dynamic: Number(row.dynamic), shared: Number(row.shared) };
  }
  return result;
}

/** Each query once per variant as a warm-up, then `runs` times more, the variants taking turns in a rotating order. */
async function measure() {
  for (const size of SIZES) {
    const number = tenant(size);
    const queries = Object.fromEntries(VARIANTS.map((variant) => [variant, workload(variant, number)]));
    for (const [q, { name, range }] of queries[VARIANTS[0]].entries()) {
      const { from, to } = rangeDates(range, today);
      for (let run = 0; run <= runs; run++) {
        for (let turn = 0; turn < VARIANTS.length; turn++) {
          const variant = VARIANTS[(run + turn) % VARIANTS.length];
          const comment = JSON.stringify({ runId, variant, size, query: name, run });
          await clickhouse(`${queries[variant][q].sql} SETTINGS use_query_cache = 0, log_comment = '${comment}' FORMAT Null`,
            { table: `events_${variant}`, site: siteId(number), from, to });
        }
      }
    }
    console.log(`  ${size} site: done`);
  }
  await clickhouse("SYSTEM FLUSH LOGS");
  return json(`SELECT JSONExtractString(log_comment, 'variant') AS variant, JSONExtractString(log_comment, 'size') AS size,
      JSONExtractString(log_comment, 'query') AS query, query_duration_ms AS ms, read_rows, read_bytes, memory_usage
    FROM system.query_log
    WHERE type = 'QueryFinish' AND log_comment != '' AND JSONExtractUInt(log_comment, 'runId') = ${runId}
      AND JSONExtractUInt(log_comment, 'run') > 0`);
}

/**
 * Checks that both variants answer every query of every measured site with the same result (lists compared as sets,
 * sums to 10 significant digits, since the order of additions may differ). The Explorer's rows are left out: the two
 * variants print the same properties in different shapes.
 */
async function sameAnswers() {
  const differences = [];
  for (const size of SIZES) {
    const number = tenant(size);
    const [maps, jsonQueries] = VARIANTS.map((variant) => workload(variant, number));
    for (const [q, query] of maps.entries()) {
      if (query.name === "explorer_latest_7d") continue;
      const { from, to } = rangeDates(query.range, today);
      const answer = async (sql, variant) => (await clickhouse(`${sql} FORMAT TSV`,
        { table: `events_${variant}`, site: siteId(number), from, to })).split("\n").map((line) => line.split("\t")
        .map((cell) => (cell.startsWith("[") ? JSON.stringify(JSON.parse(cell.replaceAll("'", '"')).sort())
          : /^-?\d+\.\d+(e[-+]?\d+)?$/.test(cell) ? Number(cell).toPrecision(10) : cell))
        .join("\t")).join("\n");
      const [a, b] = [await answer(query.sql, "maps"), await answer(jsonQueries[q].sql, "json")];
      if (a.trim() === "" || a !== b) differences.push(`${size}/${query.name}${a.trim() === "" ? " (empty)" : ""}`);
    }
  }
  return differences;
}

function summarize(rows) {
  const groups = Map.groupBy(rows, (row) => `${row.variant}|${row.size}|${row.query}`);
  return [...groups.values()].map((group) => ({
    variant: group[0].variant, size: group[0].size, query: group[0].query,
    ms: median(group.map((row) => Number(row.ms))),
    readRows: median(group.map((row) => Number(row.read_rows))),
    readBytes: median(group.map((row) => Number(row.read_bytes))),
    memory: median(group.map((row) => Number(row.memory_usage))),
  }));
}

function report({ summary, loaded, disk, placed, version }) {
  const queries = workload("maps", 0).map((query) => query.name);
  const cell = (size, query, variant, format) => {
    const row = summary.find((r) => r.size === size && r.query === query && r.variant === variant);
    return row ? format(row) : "-";
  };
  const sections = [`# ClickHouse property-storage benchmark, ${today}`, "",
    `ClickHouse ${version} on ${machine()}, scale ${scale}: ${loaded.rows.toLocaleString("en-US")} events of `
      + `${loaded.sites} sites, ${runs} measured runs per query after one warm-up (medians). `
      + "Generated by tools/benchmark/clickhouse-property-storage.mjs.", ""];
  for (const size of SIZES) {
    sections.push(`## ${size} site`, "",
      table(["Query", "maps ms", "json ms", "maps MiB read", "json MiB read", "maps memory MiB", "json memory MiB"],
        queries.map((query) => [query,
          cell(size, query, "maps", (r) => r.ms), cell(size, query, "json", (r) => r.ms),
          cell(size, query, "maps", (r) => mib(r.readBytes)), cell(size, query, "json", (r) => mib(r.readBytes)),
          cell(size, query, "maps", (r) => mib(r.memory)), cell(size, query, "json", (r) => mib(r.memory))])), "",
      `The site's own paths in \`json\`: ${placed[size].dynamic.toLocaleString("en-US")} rows with them in dynamic `
        + `subcolumns, ${placed[size].shared.toLocaleString("en-US")} in shared data.`, "");
  }
  const json = disk.find((d) => d.variant === "json");
  sections.push("## Storage and loading", "",
    table(["Variant", "Rows", "Table on disk (MiB)", "Property columns, compressed (MiB)", "Uncompressed (MiB)", "Parts",
      "Insert, site by site (s)", "Merge (s)", "Peak merge memory (MiB)"], disk.map((d) => {
      const l = loaded.loading.find((x) => x.variant === d.variant);
      return [d.variant, Number(d.rows).toLocaleString("en-US"), mib(d.bytes_on_disk), mib(d.compressed),
        mib(d.uncompressed), d.parts, l.insertSeconds, l.optimizeSeconds, mib(d.merge_memory ?? 0)];
    })), "",
    `\`json\` holds ${Number(json.all_paths).toLocaleString("en-US")} distinct paths: `
      + `${Number(json.dynamic_paths).toLocaleString("en-US")} as dynamic subcolumns, `
      + `${Number(json.shared_paths).toLocaleString("en-US")} in shared data.`, "");
  return sections.join("\n");
}

try {
  console.log(`Starting ClickHouse (${image}) as ${CONTAINER}…`);
  await startContainer();
  console.log(`Loading data (scale ${scale})…`);
  const loaded = await load();
  const version = (await json("SELECT version() AS version"))[0].version;
  const disk = await storage();
  const placed = await placement();
  const differences = await sameAnswers();
  if (differences.length) throw new Error(`The variants answer differently: ${differences.join(", ")}`);
  console.log(`Running the workload (${runs} runs per query)…`);
  const summary = summarize(await measure());
  const directory = join(root, "tools", "benchmark", "results");
  mkdirSync(directory, { recursive: true });
  const name = `property-storage-${today}-scale-${scale}`;
  writeFileSync(join(directory, `${name}.json`), `${JSON.stringify({ date: today, clickhouse: version, machine: machine(),
    scale, runs, sites: SITES, loaded, storage: disk, placement: placed, summary }, null, 2)}\n`);
  writeFileSync(join(directory, `${name}.md`), `${report({ summary, loaded, disk, placed, version })}\n`);
  console.log(`✔ Results in tools/benchmark/results/${name}.md and .json`);
} catch (error) {
  console.error(`✖ ${error.message}`);
  process.exitCode = 1;
} finally {
  if (!keep) execFileSync("docker", ["rm", "-f", CONTAINER], { stdio: "ignore" });
}
