// The parts of the ordering-key benchmark that need no ClickHouse: the table variants, the synthetic data and the
// query workload as SQL, and the statistics. Used by clickhouse-ordering-key.mjs; tested by ordering-key.test.mjs.

/** The sites of the benchmark: events per month, distinct pages, and how many sites of that size. */
export const SITES = [
  { size: "large", eventsPerMonth: 100_000_000, pages: 50_000, count: 1 },
  { size: "medium", eventsPerMonth: 1_000_000, pages: 2_000, count: 1 },
  { size: "small", eventsPerMonth: 10_000, pages: 50, count: 1 },
  // Other tenants in the same table, so the measured sites are not alone in their parts.
  { size: "background", eventsPerMonth: 50_000, pages: 200, count: 200 },
];

/** Days of data, ending today (UTC): one month at each site's monthly volume. */
export const DAYS = 30;

const HYPOTHESIS = "(site_id, environment, local_date, name, timestamp)";

/**
 * The candidates of docs/ARCHITECTURE.md section 8.3: the hypothesis, the hypothesis without `name`, the
 * hypothesis with data-skipping indexes on `name` and `pathname`, and the hypothesis with a projection in time
 * order (the Event Explorer's order and the realtime filter).
 */
export const VARIANTS = [
  { name: "hypothesis", orderBy: HYPOTHESIS, extras: [] },
  { name: "without_name", orderBy: "(site_id, environment, local_date, timestamp)", extras: [] },
  {
    name: "skip_indexes",
    orderBy: HYPOTHESIS,
    extras: [
      "INDEX name_set name TYPE set(100) GRANULARITY 4",
      "INDEX pathname_bloom pathname TYPE bloom_filter(0.01) GRANULARITY 4",
    ],
  },
  {
    name: "time_projection",
    orderBy: HYPOTHESIS,
    extras: ["PROJECTION by_time (SELECT * ORDER BY (site_id, environment, timestamp))"],
  },
];

/**
 * The `CREATE TABLE` of a variant, made from the migration's definition of `events`, so the benchmark measures
 * the real columns and settings with only the ordering key, indexes and projections changed.
 *
 * @param {string} migration the text of db/clickhouse/V2__create_events.sql
 * @param {{name: string, orderBy: string, extras: string[]}} variant
 * @param {string} database
 */
export function createTable(migration, variant, database) {
  const statement = migration.slice(migration.indexOf("CREATE TABLE"));
  const header = /^CREATE TABLE IF NOT EXISTS events\b/m;
  const orderBy = /^ORDER BY \(site_id, environment, local_date, name, timestamp\)$/m;
  const columnsEnd = /\n\)\nENGINE = MergeTree/;
  for (const [what, pattern] of [["table name", header], ["ordering key", orderBy], ["column list", columnsEnd]]) {
    if (!pattern.test(statement)) throw new Error(`The migration's ${what} has changed; update ordering-key.mjs`);
  }
  const extras = variant.extras.map((extra) => `,\n    ${extra}`).join("");
  return statement
    .replace(header, `CREATE TABLE ${database}.events_${variant.name}`)
    .replace(orderBy, `ORDER BY ${variant.orderBy}`)
    .replace(columnsEnd, `${extras}\n)\nENGINE = MergeTree`)
    .trim()
    .replace(/;$/, "");
}

/** A fixed UUID per site, so runs are repeatable and queries can name the measured sites. */
export function siteId(size, index = 0) {
  const sizes = SITES.map((site) => site.size);
  const hex = (sizes.indexOf(size) + 1).toString(16).padStart(4, "0") + index.toString(16).padStart(8, "0");
  return `00000000-0000-4000-8000-${hex}`;
}

/** A pseudo-random number in [0, 1) for row `number`, independent per `salt`. */
const random = (salt) => `(cityHash64(number, ${salt}) % 1000000) / 1000000`;

const CUSTOM_EVENTS = ["signup", "add_to_cart", "purchase", "download", "newsletter", "video_play", "search",
  "share", "contact", "login"];
const REFERRERS = ["google.com", "bing.com", "duckduckgo.com", "news.ycombinator.com", "reddit.com", "t.co",
  "linkedin.com", "github.com", "facebook.com", "youtube.com"];
const COUNTRIES = ["DE", "US", "GB", "FR", "NL", "IN", "KE", "UG", "BR", "CA", "ES", "IT", "PL", "SE", "JP"];
const BROWSERS = ["Chrome", "Safari", "Firefox", "Edge", "Samsung Internet", "Opera"];
const OPERATING_SYSTEMS = ["Windows", "macOS", "iOS", "Android", "Linux"];
const DEVICES = ["desktop", "mobile", "tablet"];

/** A skewed pick from a list: the first entries are the most frequent, like real traffic. */
const pick = (values, salt) =>
  `[${values.map((value) => `'${value}'`).join(", ")}][1 + toUInt32(pow(${random(salt)}, 2) * ${values.length})]`;

/**
 * The `INSERT … SELECT` that generates one site's month of events inside ClickHouse. Rows are spread evenly over
 * the days; about 85% are pageviews; pages, referrers, countries and browsers are skewed; a visitor sends about
 * three events a day; 2% are bots. Columns the workload does not read keep their defaults.
 *
 * @param {string} table the qualified target table
 * @param {{size: string, eventsPerMonth: number, pages: number}} site
 * @param {number} index the site's index within its size
 * @param {number} scale a factor for the number of events (1 for the full benchmark)
 * @param {string} today the last day of data, YYYY-MM-DD
 */
export function insertEvents(table, site, index, scale, today) {
  const events = Math.max(DAYS, Math.round(site.eventsPerMonth * scale));
  const visitorsPerDay = Math.max(1, Math.round(events / DAYS / 3));
  const id = siteId(site.size, index);
  return `INSERT INTO ${table} (site_id, environment, local_date, timestamp, received_at, event_id, name, visitor_id,
    hostname, pathname, referrer_host, channel, country_code, browser, os, device_type, props_string, is_bot,
    validation_status, ingest_version)
SELECT site_id, 'production', local_date, timestamp, timestamp + toIntervalMillisecond(cityHash64(number, 11) % 2000),
    generateUUIDv4(number), name,
    cityHash64('${id}', local_date, cityHash64(number, 3) % ${visitorsPerDay}),
    'site-${site.size}-${index}.example', page, referrer, if(referrer = '', 'direct', 'referral'),
    ${pick(COUNTRIES, 6)}, ${pick(BROWSERS, 7)}, ${pick(OPERATING_SYSTEMS, 8)}, ${pick(DEVICES, 9)},
    if(name = 'pageview', map(), map('plan', ${pick(["free", "pro", "team"], 10)})),
    cityHash64(number, 12) % 100 < 2, 'unvalidated', 'benchmark'
FROM (
    SELECT number, toUUID('${id}') AS site_id,
        toDate('${today}') - (number % ${DAYS}) AS local_date,
        toDateTime64(local_date, 3, 'UTC') + toIntervalMillisecond(cityHash64(number, 1) % 86400000) AS timestamp,
        if(cityHash64(number, 2) % 100 < 85, 'pageview', ${pick(CUSTOM_EVENTS, 4)}) AS name,
        concat('/p/', toString(toUInt32(pow(${random(5)}, 3) * ${site.pages}))) AS page,
        if(cityHash64(number, 13) % 2 = 0, '', ${pick(REFERRERS, 14)}) AS referrer
    FROM numbers(${events})
)`;
}

const FILTER = "site_id = toUUID({site:String}) AND environment = 'production' "
  + "AND local_date BETWEEN {from:Date} AND {to:Date} AND NOT is_bot";
const VISITORS = "uniqExact(local_date, visitor_id)";

/**
 * The queries of section 8.3 that read the raw `events` table, as the backend sends them (StatsQueries, DailyRollup,
 * UsageMetering), plus the Phase 2 and 3 queries that will read raw events (property breakdowns, the Event
 * Explorer). Totals, daily points and custom events by name read closed days from `events_daily`, so only today
 * comes from raw events; the rollup job reads each closed day once. `{site}`, `{from}`, `{to}`, `{since}` and `{day}`
 * are query parameters; `range` names the dates the query covers.
 */
export const WORKLOAD = [
  { name: "totals_today", range: "today",
    sql: `SELECT uniqExactIf(event_id, name = 'pageview'), ${VISITORS}, uniqExactIf(event_id, name != 'pageview') FROM {table:Identifier} WHERE ${FILTER}` },
  { name: "hourly_series_7d", range: "7d",
    sql: `SELECT toUnixTimestamp(toStartOfHour(timestamp, 'UTC')) AS start, uniqExactIf(event_id, name = 'pageview'), ${VISITORS} FROM {table:Identifier} WHERE ${FILTER} GROUP BY start ORDER BY start` },
  ...[["top_pages", "pathname"], ["top_referrers", "nullIf(if(referrer_host = hostname, '', referrer_host), '')"],
    ["countries", "nullIf(country_code, '')"], ["browsers", "nullIf(browser, '')"]].map(([name, expression]) => ({
    name: `${name}_7d`, range: "7d",
    sql: `SELECT ${expression} AS value, ${VISITORS} AS visitors, uniqExact(event_id) AS pageviews FROM {table:Identifier} WHERE ${FILTER} AND name = 'pageview' GROUP BY value ORDER BY visitors DESC, pageviews DESC, value ASC LIMIT 11`,
  })),
  { name: "custom_events_today", range: "today",
    sql: `SELECT name, uniqExactIf(event_id, name != 'pageview') AS custom_events, ${VISITORS} AS visitors FROM {table:Identifier} WHERE ${FILTER} AND name != 'pageview' GROUP BY name ORDER BY custom_events DESC LIMIT 11` },
  { name: "property_breakdown_30d", range: "30d",
    sql: `SELECT props_string['plan'] AS value, uniqExact(event_id) AS events FROM {table:Identifier} WHERE ${FILTER} AND name = 'purchase' GROUP BY value ORDER BY events DESC LIMIT 11` },
  { name: "visitors_now", range: "today",
    sql: `SELECT uniqExact(visitor_id) FROM {table:Identifier} WHERE ${FILTER} AND timestamp > {since:DateTime64(3, 'UTC')}` },
  // Newest first by local date, then time: the same order for the user, and one a key can be read in.
  { name: "explorer_latest_7d", range: "7d",
    sql: `SELECT timestamp, name, pathname, country_code FROM {table:Identifier} WHERE ${FILTER} ORDER BY local_date DESC, timestamp DESC LIMIT 50` },
  { name: "explorer_page_7d", range: "7d",
    sql: `SELECT timestamp, name, pathname, country_code FROM {table:Identifier} WHERE ${FILTER} AND pathname = '/p/7' ORDER BY local_date DESC, timestamp DESC LIMIT 50` },
  { name: "rollup_build_day", range: "all sites",
    sql: "SELECT local_date, site_id, environment, name, uniqExact(event_id), uniqExactState(visitor_id) FROM {table:Identifier} WHERE local_date = {day:Date} AND NOT is_bot GROUP BY local_date, site_id, environment, name" },
  { name: "usage_metering_day", range: "all sites",
    sql: `SELECT site_id, environment, count(), uniqExact(event_id) FROM {table:Identifier} WHERE local_date BETWEEN {day:Date} - 1 AND {day:Date} + 1 AND NOT is_bot AND received_at >= toDateTime64({day:Date}, 3, 'UTC') AND received_at < toDateTime64({day:Date}, 3, 'UTC') + INTERVAL 1 DAY GROUP BY site_id, environment` },
  { name: "deletion_check", range: "all dates",
    sql: "SELECT count() > 0 FROM {table:Identifier} WHERE site_id = toUUID({site:String})" },
];

/** The dates of a workload range, ending on `today`. */
export function rangeDates(range, today) {
  const days = { "30d": 30, "7d": 7, today: 1 }[range] ?? DAYS;
  const end = new Date(`${today}T00:00:00Z`);
  const start = new Date(end.getTime() - (days - 1) * 86_400_000);
  return { from: start.toISOString().slice(0, 10), to: today };
}

/** The median of a non-empty list of numbers. */
export function median(values) {
  if (values.length === 0) throw new Error("median of nothing");
  const sorted = [...values].sort((a, b) => a - b);
  const middle = Math.floor(sorted.length / 2);
  return sorted.length % 2 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2;
}

/** A Markdown table. */
export function table(header, rows) {
  const line = (cells) => `| ${cells.join(" | ")} |`;
  return [line(header), line(header.map(() => "---")), ...rows.map(line)].join("\n");
}
