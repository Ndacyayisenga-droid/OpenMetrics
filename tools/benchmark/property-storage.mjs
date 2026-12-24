// The parts of the property-storage benchmark (ADR 009) that need no ClickHouse: the two table variants, the
// synthetic multi-tenant properties and the query workload as SQL. Used by clickhouse-property-storage.mjs; tested by
// property-storage.test.mjs.

import { DAYS } from "./ordering-key.mjs";

/**
 * The tenants: events per month and how many sites of that size. Every site has its own property names, so the
 * number of distinct paths grows with the number of tenants, which is what makes the `JSON` type hard to predict.
 */
export const SITES = [
  { size: "large", eventsPerMonth: 2_000_000, count: 1 },
  { size: "medium", eventsPerMonth: 200_000, count: 1 },
  { size: "small", eventsPerMonth: 10_000, count: 1 },
  { size: "background", eventsPerMonth: 10_000, count: 1_000 },
];

/** Property paths of each site's own, named `t<tenant>_p<k>`; path k has the type `TYPES[k % 4]`. */
export const PATHS_PER_SITE = 40;

/** The value types of the tenant paths, by `k % 4`. */
export const TYPES = ["string", "number", "bool", "array"];

/** The custom event names; event `e` carries the tenant paths `(5e + j) % 40` for j = 0..4. */
export const CUSTOM_EVENTS = ["signup", "add_to_cart", "purchase", "download", "newsletter", "video_play", "search",
  "share", "contact", "login"];

/** Every custom event also carries these paths, common to all tenants. */
export const SHARED_PATHS = { string: "plan", number: "cart.value", bool: "newsletter" };

/** The properties a site's custom event `name` carries, by type: the tenant paths and the shared ones. */
export function eventPaths(tenant, name) {
  const e = CUSTOM_EVENTS.indexOf(name);
  if (e < 0) throw new Error(`Unknown event ${name}`);
  const paths = { string: [SHARED_PATHS.string], number: [SHARED_PATHS.number], bool: [SHARED_PATHS.bool], array: [] };
  for (let j = 0; j < 5; j++) {
    const k = (5 * e + j) % PATHS_PER_SITE;
    paths[TYPES[k % 4]].push(`t${tenant}_p${k}`);
  }
  return paths;
}

/** The tenant number of a site: the measured sites first, then the background sites. */
export function tenant(size, index = 0) {
  let offset = 0;
  for (const site of SITES) {
    if (site.size === size) {
      if (index >= site.count) throw new Error(`No ${size} site ${index}`);
      return offset + index;
    }
    offset += site.count;
  }
  throw new Error(`Unknown size ${size}`);
}

/** A fixed UUID per tenant, so runs are repeatable and queries can name the measured sites. */
export const siteId = (number) => `00000000-0000-4000-8000-${number.toString(16).padStart(12, "0")}`;

const PROPS_COLUMNS = /^ {4}(?:-- .*\n {4})*props_(?:string|number|bool|array|null) .*\n/gm;

/**
 * The `CREATE TABLE` of a variant from the migration's definition of `events`: `maps` is the migration's table as it
 * is (ADR 009's typed maps); `json` replaces the five property columns with one `props JSON` column, last.
 *
 * @param {string} migration the text of db/clickhouse/V2__create_events.sql
 * @param {"maps" | "json"} variant
 * @param {string} database
 */
export function createTable(migration, variant, database) {
  const statement = migration.slice(migration.indexOf("CREATE TABLE"));
  const header = /^CREATE TABLE IF NOT EXISTS events\b/m;
  const columnsEnd = /\n\)\nENGINE = MergeTree/;
  const props = statement.match(PROPS_COLUMNS) ?? [];
  for (const [what, ok] of [["table name", header.test(statement)], ["column list", columnsEnd.test(statement)],
    ["property columns", props.length === 5]]) {
    if (!ok) throw new Error(`The migration's ${what} changed; update property-storage.mjs`);
  }
  let sql = statement.replace(header, `CREATE TABLE ${database}.events_${variant}`);
  if (variant === "json") {
    sql = sql.replace(PROPS_COLUMNS, "").replace(columnsEnd, ",\n    props             JSON\n)\nENGINE = MergeTree");
  } else if (variant !== "maps") {
    throw new Error(`Unknown variant ${variant}`);
  }
  return sql.trim().replace(/;$/, "");
}

/** The variants, in the order they are reported. */
export const VARIANTS = ["maps", "json"];

/** A pseudo-random choice for row `number`, independent per `salt`. */
const hash = (salt) => `cityHash64(number, ${salt})`;

/** The map of a site's own paths of one type in event `ks`, with values from the `value` expression of `k`. */
const typedMap = (type, value) => `mapFromArrays(
        arrayMap(k -> concat('t', toString(tenant), '_p', toString(k)), arrayFilter(k -> k % 4 = ${TYPES.indexOf(type)}, ks)),
        arrayMap(k -> ${value}, arrayFilter(k -> k % 4 = ${TYPES.indexOf(type)}, ks)))`;

/**
 * The `INSERT … SELECT` that generates one site's month of events in the typed maps: 40% pageviews without
 * properties, 60% custom events with the tenant paths of `eventPaths` and the shared paths. Values repeat like real
 * ones: 20 strings per path, numbers with two decimals, arrays of 1 to 3 short strings.
 *
 * @param {string} table the qualified target table, with the migration's columns
 * @param {{size: string, eventsPerMonth: number}} site
 * @param {number} number the site's tenant number
 * @param {number} scale a factor for the number of events
 * @param {string} today the last day of data, YYYY-MM-DD
 */
export function insertEvents(table, site, number, scale, today) {
  const events = Math.max(DAYS, Math.round(site.eventsPerMonth * scale));
  const names = `[${CUSTOM_EVENTS.map((name) => `'${name}'`).join(", ")}]`;
  return `INSERT INTO ${table} (site_id, environment, local_date, timestamp, received_at, event_id, name, visitor_id,
    hostname, pathname, props_string, props_number, props_bool, props_array, is_bot, validation_status, ingest_version)
SELECT toUUID('${siteId(number)}'), 'production', local_date, timestamp, timestamp, generateUUIDv4(number), name,
    cityHash64(${number}, local_date, ${hash(3)} % ${Math.max(1, Math.round(events / DAYS / 3))}),
    'site-${number}.example', concat('/p/', toString(${hash(5)} % 200)),
    mapFilter((k, v) -> custom, mapUpdate(map('plan', ['free', 'pro', 'team'][1 + ${hash(10)} % 3]),
        ${typedMap("string", `concat('v', toString(cityHash64(number, k) % 20))`)})),
    mapFilter((k, v) -> custom, mapUpdate(map('cart.value', (${hash(11)} % 100000) / 100),
        ${typedMap("number", "(cityHash64(number, k) % 100000) / 100")})),
    mapFilter((k, v) -> custom, mapUpdate(map('newsletter', ${hash(12)} % 2 = 0),
        ${typedMap("bool", "cityHash64(number, k) % 2 = 0")})),
    mapFilter((k, v) -> custom, ${typedMap("array", "arrayMap(i -> concat('a', toString(cityHash64(number, k, i) % 10)), range(1 + cityHash64(number, k) % 3))")}),
    false, 'unvalidated', 'benchmark'
FROM (
    SELECT number, ${number} AS tenant,
        toDate('${today}') - (number % ${DAYS}) AS local_date,
        toDateTime64(local_date, 3, 'UTC') + toIntervalMillisecond(${hash(1)} % 86400000) AS timestamp,
        ${hash(2)} % 100 >= 40 AS custom,
        ${hash(4)} % ${CUSTOM_EVENTS.length} AS e,
        if(custom, ${names}[1 + e], 'pageview') AS name,
        arrayMap(j -> (5 * e + j) % ${PATHS_PER_SITE}, range(5)) AS ks
    FROM numbers(${events})
)`;
}

/** One map's `"key":value` pairs, for building a JSON object from the maps. */
const pairs = (column) =>
  `arrayMap((k, v) -> concat(toJSONString(k), ':', toJSONString(v)), mapKeys(${column}), mapValues(${column}))`;

/**
 * The JSON object of an event's properties, built from its maps: what a client would send for the `json` variant.
 * Dotted paths stay dotted keys; the `JSON` type stores them as nested paths either way.
 */
export const JSON_TEXT = `concat('{', arrayStringConcat(arrayConcat(${pairs("props_string")}, ${pairs("props_number")},
    ${pairs("props_bool")}, ${pairs("props_array")}), ','), '}')`;

/**
 * The `INSERT … SELECT` that copies one site's generated events into a variant. The source has the migration's
 * columns and `props_text`, the JSON text of `JSON_TEXT`, made beforehand so that the insert of `json` measures parsing
 * and writing, not building the text. One site at a time, like ingestion's small batches: one insert of all 12 million
 * rows into `json` exceeded 12 GiB of memory.
 */
export function copyEvents(source, target, variant, site) {
  const where = `WHERE site_id = toUUID('${site}')`;
  if (variant === "maps") return `INSERT INTO ${target} SELECT * EXCEPT (props_text) FROM ${source} ${where}`;
  if (variant !== "json") throw new Error(`Unknown variant ${variant}`);
  return `INSERT INTO ${target} SELECT * EXCEPT (props_string, props_number, props_bool, props_array, props_null, props_text),
    props_text FROM ${source} ${where}`;
}

const FILTER = "site_id = toUUID({site:String}) AND environment = 'production' "
  + "AND local_date BETWEEN {from:Date} AND {to:Date} AND NOT is_bot";

/**
 * How each variant reads one property path of a type: a map lookup, or the JSON path's typed subcolumn. A number is
 * read with a cast, because `JSON` stores a whole number such as 512 as `Int64` and others as `Float64`, so reading
 * only the `Float64` subcolumn would miss some values.
 */
export function property(variant, type, path) {
  if (!/^[a-z0-9_.]+$/.test(path)) throw new Error(`Unexpected path ${path}`);
  if (variant === "maps") return `props_${type}['${path}']`;
  const column = `props.${path.split(".").map((part) => `\`${part}\``).join(".")}`;
  if (type === "number") return `CAST(${column}, 'Nullable(Float64)')`;
  const jsonType = { string: "String", bool: "Bool", array: "Array(Nullable(String))" }[type];
  return `${column}.:\`${jsonType}\``;
}

/**
 * The property queries of Phases 2 and 3, for one site: a breakdown by one of the site's own string paths, the sum
 * of one of its own number paths, the same over a path every tenant has, a filter on a shared path, the Event
 * Explorer's latest events with all their properties, and the paths seen per event name (the observed-properties
 * catalogue). Paths are part of the SQL, because a `JSON` path cannot be a query parameter.
 *
 * @param {"maps" | "json"} variant
 * @param {number} number the site's tenant number
 * @returns {{name: string, range: string, sql: string}[]}
 */
export function workload(variant, number) {
  const purchase = eventPaths(number, "purchase");
  const own = (type) => purchase[type].find((path) => path.startsWith("t"));
  const allProps = variant === "maps" ? "props_string, props_number, props_bool, props_array" : "props";
  const paths = variant === "maps"
    ? "groupUniqArrayArray(arrayConcat(mapKeys(props_string), mapKeys(props_number), mapKeys(props_bool), mapKeys(props_array)))"
    : "distinctJSONPaths(props)";
  return [
    { name: "own_string_breakdown_30d", range: "30d",
      sql: `SELECT ${property(variant, "string", own("string"))} AS value, count() AS events FROM {table:Identifier} WHERE ${FILTER} AND name = 'purchase' GROUP BY value ORDER BY events DESC, value LIMIT 11` },
    { name: "own_number_sum_30d", range: "30d",
      sql: `SELECT sum(${property(variant, "number", own("number"))}) FROM {table:Identifier} WHERE ${FILTER} AND name = 'purchase'` },
    { name: "shared_number_sum_30d", range: "30d",
      sql: `SELECT sum(${property(variant, "number", SHARED_PATHS.number)}) FROM {table:Identifier} WHERE ${FILTER} AND name = 'purchase'` },
    { name: "shared_string_filter_30d", range: "30d",
      sql: `SELECT count(), uniqExact(local_date, visitor_id) FROM {table:Identifier} WHERE ${FILTER} AND ${property(variant, "string", SHARED_PATHS.string)} = 'pro'` },
    { name: "explorer_latest_7d", range: "7d",
      sql: `SELECT timestamp, name, pathname, ${allProps} FROM {table:Identifier} WHERE ${FILTER} ORDER BY local_date DESC, timestamp DESC LIMIT 50` },
    { name: "observed_paths_7d", range: "7d",
      sql: `SELECT name, ${paths} AS paths FROM {table:Identifier} WHERE ${FILTER} AND name != 'pageview' GROUP BY name ORDER BY name` },
  ];
}
