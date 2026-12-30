# Benchmarks

| File | Description |
| --- | --- |
| [clickhouse-ordering-key.mjs](clickhouse-ordering-key.mjs) | `pnpm benchmark:ordering-key`: measures the ordering key of the ClickHouse `events` table against the alternatives of docs/ARCHITECTURE.md section 8.3 ([ADR 019](../../docs/adr/019-clickhouse-ordering-key.md)) |
| [ordering-key.mjs](ordering-key.mjs) | The variants, the data generator and the query workload, as pure functions |
| [ordering-key.test.mjs](ordering-key.test.mjs) | Unit tests: `node --test tools/benchmark/ordering-key.test.mjs` |
| [results/](results/) | The recorded runs, as Markdown and JSON |
| [generate-events.mjs](generate-events.mjs) | Prints the generator's inserts for the `events` table as JSON, for the query budgets |
| [generate-events.test.mjs](generate-events.test.mjs) | Unit tests: `node --test tools/benchmark/generate-events.test.mjs` |
| [budgets.json](budgets.json) | The query budgets: the data's scale, the runs, and the p95 budget of each query in milliseconds |
| [clickhouse-property-storage.mjs](clickhouse-property-storage.mjs) | `pnpm benchmark:property-storage`: measures the typed property maps against the ClickHouse `JSON` type ([ADR 009](../../docs/adr/009-typed-property-maps.md)) |
| [property-storage.mjs](property-storage.mjs) | Its table variants, multi-tenant property generator and query workload, as pure functions |
| [property-storage.test.mjs](property-storage.test.mjs) | Unit tests: `node --test tools/benchmark/property-storage.test.mjs` |

## Ordering-key benchmark

```sh
pnpm benchmark:ordering-key                       # the full run: about 111 million events per variant
pnpm benchmark:ordering-key --scale=0.01 --runs=2 # a quick check in under a minute
pnpm benchmark:ordering-key --keep                # leaves the loaded container running …
pnpm benchmark:ordering-key --reuse --runs=3      # … to measure again without loading
```

It needs Docker and nothing else. It starts its own ClickHouse container, `openmetrics-benchmark-clickhouse`, from the image pinned in `deploy/docker-compose.yml`, on `127.0.0.1:18123`, and removes it at the end. The local stack is not touched.

Loading the full scale takes about an hour and a half on a laptop (generating 111 million events, then copying and merging them into each variant). `--keep` leaves the container running, and `--reuse` measures again on its data, with the dates the data was generated for. Remove it afterwards with `docker rm -f openmetrics-benchmark-clickhouse`.

### What it compares

Each variant is the `CREATE TABLE` of `db/clickhouse/V2__create_events.sql` with another name and key, so the columns, partitioning and TTL stay those of the migration. If the migration changes so that the statement can no longer be rewritten, the benchmark stops with an error instead of measuring something else.

| Variant | Key and extras |
| --- | --- |
| `hypothesis` | `ORDER BY (site_id, environment, local_date, name, timestamp)` |
| `without_name` | `ORDER BY (site_id, environment, local_date, timestamp)` |
| `skip_indexes` | The hypothesis, a `set(100)` index on `name` and a `bloom_filter(0.01)` index on `pathname` |
| `time_projection` | The hypothesis and a projection ordered by `(site_id, environment, timestamp)` |

### The data

One month (30 local dates up to today) for:

| Site | Events per month | Pages |
| --- | --- | --- |
| large | 100 million | 50,000 |
| medium | 1 million | 2,000 |
| small | 10 thousand | 50 |
| 200 background sites | 50 thousand each | 200 |

The background sites stand for the other tenants that share the parts. The events are generated in ClickHouse from `numbers()` with hash-based pseudo-random values: 85% pageviews and 10 custom event names, page popularity skewed towards a few pages, half of the traffic direct, about three events per visitor and day, and 2% bots. The data is loaded once into `hypothesis`, copied into the other variants and merged with `OPTIMIZE TABLE … FINAL`, so every variant holds the same rows in fully merged parts.

### The workload

The queries of section 8.3 that read the raw `events` table, as the backend sends them (`StatsQueries`, `DailyRollup`, `UsageMetering`), and the Phase 2 and 3 queries that will read it:

| Query | Range | Why raw |
| --- | --- | --- |
| `totals_today` | today | Totals read closed days from `events_daily`, today from raw events |
| `hourly_series_7d` | 7 days | Hourly points always read raw events |
| `top_pages_7d`, `top_referrers_7d`, `countries_7d`, `browsers_7d` | 7 days | Breakdowns read raw events until the dimension rollups (Phase 2) |
| `custom_events_today` | today | Custom events by name read closed days from `events_daily` |
| `property_breakdown_30d` | 30 days | Phase 2: one event name's property values |
| `visitors_now` | last 5 minutes | Always raw |
| `explorer_latest_7d`, `explorer_page_7d` | 7 days | Phase 3 Event Explorer: the latest 50 events, and those of one page |
| `rollup_build_day` | one day, all sites | The rollup job, once per closed day |
| `usage_metering_day` | one day, all sites | The metering job, by `received_at` |
| `deletion_check` | all dates | Verifying a site's deletion |

Totals and daily points over 30 days are left out: the backend reads them from `events_daily`. The queries run for the large, medium and small sites; the two jobs run once, for all sites.

Each query runs once per variant as a warm-up and then `--runs` times (default 5). Within a run the variants take turns in a rotating order. The query cache is off. Duration, rows and bytes read, memory and selected marks come from `system.query_log`; the reports show medians.

### Reading the results

Rows read and marks selected depend only on the key and the data, so they are the same on every machine and say how well a key prunes. Durations depend on the machine and are best compared between variants of one run.

## Property-storage benchmark

```sh
pnpm benchmark:property-storage                       # the recorded run: 3 million events, about 10 minutes
pnpm benchmark:property-storage --scale=0.02 --runs=1 # a quick check in about two minutes
pnpm benchmark:property-storage --keep                # leaves the container running to look at the tables
```

Like the ordering-key benchmark it needs only Docker, and uses the same container name and port, so the two cannot run at the same time.

### What it compares

| Variant | Property columns |
| --- | --- |
| `maps` | The migration's table as it is: `props_string`, `props_number`, `props_bool`, `props_array` and `props_null` ([ADR 009](../../docs/adr/009-typed-property-maps.md)) |
| `json` | The same table with one `props JSON` column instead, with ClickHouse's default settings (1,024 dynamic paths per part, the rest in shared data) |

### The data

One month for a large site (2 million events at `--scale=1`), a medium site (200,000), a small site (10,000) and 1,000 background sites (10,000 each); the default scale, 0.25, is a quarter of each, with the same tenants and paths. 40% are pageviews without properties; the other 60% are 10 custom event names. Each custom event carries 5 of its site's own 40 property paths (`t<tenant>_p<k>`: strings, numbers, booleans and arrays), so the table holds about 40,000 distinct paths, plus 3 paths every site has (`plan`, `cart.value`, `newsletter`). The events are generated once into a source table with the maps and the same properties as JSON text, then inserted into both variants one site at a time, with background merges paused, and merged with `OPTIMIZE TABLE … FINAL`, so the insert of `json` measures parsing and writing, not building the text. At scale 1 (12 million events) the `json` table runs out of ClickHouse's 12 GiB of memory, in one insert, in background merges and in the final merge; the details are in ADR 009.

### The workload

For each measured site: a breakdown by one of its own string paths and the sum of one of its own number paths over 30 days, the same sum and a filter over the shared paths, the Event Explorer's latest 50 events with all properties, and the paths seen per event name (the observed-properties catalogue). Before measuring, the benchmark checks that both variants give the same answers, and stops if they do not. With `JSON` a number is read with a cast, because whole numbers are stored as `Int64` and the others as `Float64`.

## Query budgets

The performance budgets of the main stats queries (issue #105): `QueryBudgetsBenchmark` in the backend loads the
generator's month of events (the sites above, at scale 0.1: 10 million events for the large site) into ClickHouse in
Testcontainers, builds `events_daily`, `sessions`, `pages_daily` and `breakdowns_daily` with the real jobs for every closed day, and
runs the queries of the Dashboard, the Reports tabs and the Live page through `StatsRepository`, as the API sends
them. Each query runs once as a warm-up and then `runs` times for the large, the medium and the small site; the
benchmark records the p50 and p95 durations (in the report and in the log) and fails if a p95 is over its budget in [budgets.json](budgets.json), if a
query fails (for example over the query limits of `StatsProperties`), or if a measured query has no budget.

```sh
pnpm benchmark:budgets                     # the budgets' scale and runs; fails on a regression
cd services/backend && ./mvnw verify -DskipUnitTests -Dit.test=QueryBudgetsBenchmark -Dsurefire.failIfNoSpecifiedTests=false \
  -Dbenchmark.scale=0.01 -Dbenchmark.runs=5   # a quick look; another scale or number of runs is only reported
```

It needs Docker and Node.js. The report is written to `services/backend/target/benchmark/` as Markdown and JSON.
The workflow [query-budgets.yml](../../.github/workflows/query-budgets.yml) runs it weekly, by hand, and on pull
requests that change the stats queries, the ClickHouse schema or the benchmark; the report is in the job summary.

The budgets come from a run on GitHub's standard runners: twice each query's p95 there, at least 25 ms, rounded up to
5 ms (the runs varied little: no p95 was more than 1.3 times its median). A query that read the raw events instead of
the rollups would take several times longer and fail: the large site's top pages took about 1.3 s from the raw events on a laptop, against
a budget of 315 ms.
`known` lists queries known to be over budget or to fail, each with the issues.md entry that tracks it: they are
reported but do not fail the job. Remove the entry with the fix, and give the query a budget.

A query that gets slower than its budget fails the job; change a budget only with the reason in the pull
request, for example a new query that reads more on purpose. Durations on another machine are not comparable with the
budgets: compare runs on the same machine.
