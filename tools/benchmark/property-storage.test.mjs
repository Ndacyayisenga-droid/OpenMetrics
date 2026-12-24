// node --test tools/benchmark/property-storage.test.mjs: the SQL of the property-storage benchmark, without ClickHouse.

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import {
  copyEvents, createTable, CUSTOM_EVENTS, eventPaths, insertEvents, PATHS_PER_SITE, property, SHARED_PATHS, siteId,
  SITES, tenant, TYPES, VARIANTS, workload,
} from "./property-storage.mjs";

const migration = readFileSync(join(dirname(fileURLToPath(import.meta.url)), "..", "..", "db", "clickhouse",
  "V2__create_events.sql"), "utf8");

test("maps is the migration's table; json has one JSON column instead of the five property columns", () => {
  const maps = createTable(migration, "maps", "benchmark");
  const json = createTable(migration, "json", "benchmark");
  assert.ok(maps.startsWith("CREATE TABLE benchmark.events_maps\n"));
  assert.ok(json.startsWith("CREATE TABLE benchmark.events_json\n"));
  for (const column of ["props_string", "props_number", "props_bool", "props_array", "props_null"]) {
    assert.match(maps, new RegExp(`\\n {4}${column} `), column);
    assert.doesNotMatch(json, new RegExp(column), column);
  }
  assert.match(json, /ingest_version {4}LowCardinality\(String\),\n {4}props {13}JSON\n\)\nENGINE = MergeTree/);
  for (const sql of [maps, json]) {
    assert.match(sql, /ORDER BY \(site_id, environment, local_date, name, timestamp\)/);
    assert.match(sql, /PARTITION BY toYYYYMM\(local_date\)/);
    assert.doesNotMatch(sql, /;$/);
  }
  // Everything but the property columns is the same.
  const rest = (sql) => sql.split("\n").filter((line) => !/props|^ {4}-- /.test(line)).join("\n")
    .replace(/events_(maps|json)/, "events").replace(/,\n\)/, "\n)");
  assert.equal(rest(json), rest(maps));
});

test("a changed migration is refused instead of benchmarking the wrong table", () => {
  assert.throws(() => createTable(migration.replace("props_null        Array(LowCardinality(String)),\n", ""), "json",
    "benchmark"), /property columns changed/);
  assert.throws(() => createTable(migration, "other", "benchmark"), /Unknown variant/);
});

test("every custom event carries five of the tenant's own paths and the three shared ones", () => {
  for (const name of CUSTOM_EVENTS) {
    const paths = eventPaths(7, name);
    const own = Object.values(paths).flat().filter((path) => path.startsWith("t7_p"));
    assert.equal(own.length, 5, name);
    for (const [type, list] of Object.entries(paths)) {
      for (const path of list.filter((p) => p.startsWith("t"))) {
        assert.equal(TYPES[Number(path.split("_p")[1]) % 4], type, path);
        assert.ok(Number(path.split("_p")[1]) < PATHS_PER_SITE, path);
      }
    }
    assert.deepEqual([paths.string[0], paths.number[0], paths.bool[0]], Object.values(SHARED_PATHS));
  }
  // Purchase has an own string and an own number path, which the workload reads.
  const purchase = eventPaths(0, "purchase");
  assert.ok(purchase.string.some((p) => p.startsWith("t0_")) && purchase.number.some((p) => p.startsWith("t0_")));
  assert.throws(() => eventPaths(0, "pageview"), /Unknown event/);
});

test("tenants are numbered measured sites first, with fixed ids", () => {
  assert.deepEqual([tenant("large"), tenant("medium"), tenant("small"), tenant("background", 0), tenant("background", 999)],
    [0, 1, 2, 3, 1002]);
  assert.throws(() => tenant("background", 1000), /No background site/);
  assert.equal(siteId(1002), "00000000-0000-4000-8000-0000000003ea");
  assert.equal(SITES.reduce((sum, site) => sum + site.count, 0), 1003);
});

test("the generator writes the four maps, a month of the site's events, and properties only for custom events", () => {
  const sql = insertEvents("benchmark.source", SITES[0], 0, 0.5, "2026-12-31");
  assert.match(sql, /FROM numbers\(1000000\)/);
  assert.match(sql, /toDate\('2026-12-31'\) - \(number % 30\)/);
  assert.match(sql, /props_string, props_number, props_bool, props_array, is_bot/);
  assert.equal(sql.match(/mapFilter\(\(k, v\) -> custom,/g).length, 4);
  assert.match(sql, /toUUID\('00000000-0000-4000-8000-000000000000'\)/);
  assert.match(insertEvents("t", SITES[2], 2, 0.0001, "2026-12-31"), /numbers\(30\)/, "at least one event a day");
});

test("both variants are copied from the same source, json from its JSON text", () => {
  const site = siteId(5);
  assert.equal(copyEvents("s", "t", "maps", site), `INSERT INTO t SELECT * EXCEPT (props_text) FROM s WHERE site_id = toUUID('${site}')`);
  assert.match(copyEvents("s", "t", "json", site), /EXCEPT \(props_string, props_number, props_bool, props_array, props_null, props_text\),\n {4}props_text FROM s WHERE site_id = toUUID\('00000000-0000-4000-8000-000000000005'\)$/);
  assert.throws(() => copyEvents("s", "t", "other", site), /Unknown variant/);
});

test("properties are read from the map of their type, or the JSON path, numbers with a cast", () => {
  assert.equal(property("maps", "number", "cart.value"), "props_number['cart.value']");
  assert.equal(property("json", "number", "cart.value"), "CAST(props.`cart`.`value`, 'Nullable(Float64)')");
  assert.equal(property("json", "string", "t3_p12"), "props.`t3_p12`.:`String`");
  assert.equal(property("json", "bool", "newsletter"), "props.`newsletter`.:`Bool`");
  assert.throws(() => property("json", "string", "x'; DROP TABLE events; --"), /Unexpected path/);
});

test("the workload asks the same questions of both variants, about the site's own and shared paths", () => {
  const [maps, json] = VARIANTS.map((variant) => workload(variant, 2));
  assert.deepEqual(maps.map((q) => [q.name, q.range]), json.map((q) => [q.name, q.range]));
  assert.match(maps[0].sql, /props_string\['t2_p12'\]/);
  assert.match(json[0].sql, /props\.`t2_p12`\.:`String`/);
  assert.match(maps[1].sql, /props_number\['t2_p13'\]/);
  assert.match(maps[2].sql, /props_number\['cart\.value'\]/);
  assert.match(json[3].sql, /props\.`plan`\.:`String` = 'pro'/);
  assert.match(json.at(-1).sql, /distinctJSONPaths\(props\)/);
  for (const query of [...maps, ...json]) assert.match(query.sql, /site_id = toUUID\(\{site:String\}\)/, query.name);
});
