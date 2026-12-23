// node --test tools/benchmark/ordering-key.test.mjs: the SQL and statistics of the ordering-key benchmark, without ClickHouse.

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import { createTable, insertEvents, median, rangeDates, siteId, SITES, table, VARIANTS, WORKLOAD } from "./ordering-key.mjs";

const migration = readFileSync(join(dirname(fileURLToPath(import.meta.url)), "..", "..", "db", "clickhouse",
  "V2__create_events.sql"), "utf8");

test("each variant is the migration's table with only its key, indexes and projections changed", () => {
  for (const variant of VARIANTS) {
    const sql = createTable(migration, variant, "benchmark");
    assert.match(sql, new RegExp(`^CREATE TABLE benchmark\\.events_${variant.name}\\n`));
    assert.match(sql, new RegExp(`\\nORDER BY ${variant.orderBy.replace(/[()]/g, "\\$&")}\\n`));
    assert.match(sql, /PARTITION BY toYYYYMM\(local_date\)/);
    assert.match(sql, /TTL local_date \+ INTERVAL 24 MONTH DELETE/);
    assert.match(sql, /ingest_version    LowCardinality\(String\)/);
    for (const extra of variant.extras) assert.ok(sql.includes(`    ${extra}`), extra);
    assert.doesNotMatch(sql, /;$/);
  }
});

test("a changed migration is refused instead of benchmarking the wrong table", () => {
  const changed = migration.replace("ORDER BY (site_id, environment, local_date, name, timestamp)", "ORDER BY (site_id)");
  assert.throws(() => createTable(changed, VARIANTS[0], "benchmark"), /ordering key has changed/);
});

test("site IDs are fixed, distinct UUIDs", () => {
  const ids = SITES.flatMap((site) => Array.from({ length: site.count }, (_, index) => siteId(site.size, index)));
  assert.equal(new Set(ids).size, ids.length);
  for (const id of ids) assert.match(id, /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-8[0-9a-f]{3}-[0-9a-f]{12}$/);
  assert.equal(siteId("large"), siteId("large", 0));
});

test("the generator scales the site's monthly events, with at least one per day", () => {
  const large = SITES.find((site) => site.size === "large");
  assert.match(insertEvents("t", large, 0, 1, "2026-12-22"), /FROM numbers\(100000000\)/);
  assert.match(insertEvents("t", large, 0, 0.01, "2026-12-22"), /FROM numbers\(1000000\)/);
  assert.match(insertEvents("t", SITES.find((site) => site.size === "small"), 0, 0.0001, "2026-12-22"),
    /FROM numbers\(30\)/);
  assert.match(insertEvents("t", large, 0, 1, "2026-12-22"), /toDate\('2026-12-22'\) - \(number % 30\)/);
});

test("every workload query reads the table and binds its values as parameters", () => {
  assert.equal(new Set(WORKLOAD.map((query) => query.name)).size, WORKLOAD.length);
  for (const query of WORKLOAD) {
    assert.match(query.sql, /FROM \{table:Identifier\}/, query.name);
    assert.doesNotMatch(query.sql, /'0000/, `${query.name} names no site literally`);
    if (!query.range.startsWith("all ")) {
      for (const filter of ["site_id = toUUID({site:String})", "environment = 'production'",
        "local_date BETWEEN {from:Date} AND {to:Date}", "NOT is_bot"]) {
        assert.ok(query.sql.includes(filter), `${query.name} filters like the backend: ${filter}`);
      }
    }
  }
});

test("ranges end today and include both ends", () => {
  assert.deepEqual(rangeDates("30d", "2026-12-22"), { from: "2026-11-23", to: "2026-12-22" });
  assert.deepEqual(rangeDates("7d", "2026-12-22"), { from: "2026-12-16", to: "2026-12-22" });
  assert.deepEqual(rangeDates("today", "2026-12-22"), { from: "2026-12-22", to: "2026-12-22" });
});

test("median and table", () => {
  assert.equal(median([5, 1, 3]), 3);
  assert.equal(median([4, 1, 3, 2]), 2.5);
  assert.throws(() => median([]));
  assert.equal(table(["a", "b"], [[1, 2]]), "| a | b |\n| --- | --- |\n| 1 | 2 |");
});
