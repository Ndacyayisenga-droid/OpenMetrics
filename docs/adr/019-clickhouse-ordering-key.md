# 019. ClickHouse ordering key of the events table

- **Status:** Accepted
- **Date:** 2026-12-22
- **Related:** [ARCHITECTURE.md](../ARCHITECTURE.md) sections 0.1 (change 9), 8.3 and 8.4; [ADR 004](004-clickhouse-and-postgresql.md); issue #72; the benchmark in [tools/benchmark](../../tools/benchmark/README.md) and its [results](../../tools/benchmark/results/ordering-key-2026-12-22-scale-1.md)

## Context

The `events` table (`db/clickhouse/V2__create_events.sql`) has been created with the starting hypothesis of section 8.3:

- `PARTITION BY toYYYYMM(local_date)`
- `ORDER BY (site_id, environment, local_date, name, timestamp)`

The ordering key decides which granules ClickHouse reads for a query. It cannot be changed in place: a new key means creating a new table and copying every row. So the key had to be measured against the alternatives of section 8.3 before real data arrived.

**The alternatives:**

- `without_name`: `(site_id, environment, local_date, timestamp)`
- `skip_indexes`: the hypothesis, plus a `set(100)` index on `name` and a `bloom_filter(0.01)` index on `pathname`
- `time_projection`: the hypothesis, plus a projection ordered by `(site_id, environment, timestamp)`

**The benchmark** (`pnpm benchmark:ordering-key`, see [tools/benchmark/README.md](../../tools/benchmark/README.md)):

- **Data:** one month of synthetic events, 111 million in total:
  - a large site with 100 million events a month;
  - a medium site with 1 million;
  - a small site with 10 thousand;
  - 200 background sites with 50 thousand each.
- **Variants:** the same data in every variant, fully merged.
- **Workload:** the queries of section 8.3 that read raw events, as the backend sends them.
  - Totals, daily points and custom events by name read closed days from `events_daily`, so only today comes from raw events.
  - Hourly points and breakdowns read raw events.
  - Also measured: the rollup and metering jobs, the deletion check, and the Phase 2 and 3 queries that will read raw events (a property breakdown for one event name, the Event Explorer).
- **Setup:**
  - ClickHouse 26.8 in Docker on an Apple M4 laptop (VM: 10 CPUs, 15 GiB).
  - Three measured runs per query after a warm-up; medians.

Rows read depend only on the key and the data. Durations depend on the machine.

**Large site** (100 million events a month):

| Query | Hypothesis | Without `name` | Skip indexes | Projection |
| --- | --- | --- | --- | --- |
| Property breakdown, one event name, 30 days | **1.9 M rows, 0.86 s** | 100 M rows, 6.7 s | 1.8 M rows, 1.4 s | 1.9 M rows, 0.90 s |
| Custom events by name, today | **0.5 M rows, 0.15 s** | 3.3 M rows, 0.29 s | 0.5 M rows, 0.19 s | 0.5 M rows, 0.23 s |
| Pageview breakdowns, 7 days | 19.9 M rows, 41–86 s | 23.3 M rows, 35–89 s | 19.9 M rows, 42–74 s | 19.9 M rows, 42–97 s |
| Hourly points, 7 days | 23.3 M rows, 12.9 s | 23.3 M rows, 13.7 s | 23.3 M rows, 14.6 s | 23.3 M rows, 14.8 s |
| Totals, today | 3.3 M rows, 1.7 s | 3.3 M rows, 2.2 s | 3.3 M rows, 4.1 s | 3.3 M rows, 2.3 s |
| Event Explorer, latest 50, 7 days | 22 M rows, 0.47 s | **87 K rows, 0.03 s** | 23 M rows, 0.50 s | 22 M rows, 0.69 s |
| Event Explorer, one page, 7 days | 23 M rows, 0.95 s | **0.35 M rows, 0.07 s** | 23 M rows, 1.1 s | 23 M rows, 1.0 s |
| Rollup build, one day, all sites | 5.8 M rows, 1.6 s | 5.3 M rows, 1.2 s | 5.3 M rows, 1.3 s | 5.3 M rows, 1.3 s |
| Usage metering, one day, all sites | 5.9 M rows, 1.0 s | 5.3 M rows, 1.4 s | 5.4 M rows, 1.5 s | 5.4 M rows, 1.3 s |
| **Storage (all 111 M events)** | **4.7 GiB** | 4.8 GiB | 4.8 GiB | 9.6 GiB |

**Medium and small sites:**

- Every query takes under 0.2 s with every variant.
- A site of that size fills only a few granules (8,192 rows each) per day, so the variants differ by tens of thousands of rows at most.
- The largest difference is the medium site's 30-day property breakdown: 0.29 M rows with the hypothesis against 1.0 M without `name`.

**What the numbers show:**

- **`name` in the key pays off for every query restricted to event names.** The 30-day property breakdown reads 54 times fewer rows than without `name`, and custom events by name read 6 times fewer. Breakdowns, which read pageviews only, read 15% fewer.
- **Without `name`, events are stored in time order within a day,** so the Event Explorer reads the newest events directly. With the hypothesis it reads the whole range. It still answers in under a second for the largest site, and it is a Phase 3 feature.
- **The skip indexes prune nothing.** `name` is already in the key, and a page's events are spread over every granule, so the bloom filter on `pathname` matches them all.
- **The projection doubles storage and is used only by `visitors_now`.** With it, that query reads 14 thousand rows instead of 75 thousand, but it takes 30 ms without the projection anyway. ClickHouse did not use the projection for the Event Explorer, which filters and sorts by local date, a column the projection's order leaves out.
- **No key makes breakdowns or hourly points of a large site cheap.** The time goes into exact distinct counts over millions of event IDs, not into reading. The backend stops a stats query after 5 s or 2 GB, so these queries would fail for a site of 100 million events a month whatever the key. That is a rollup question, not a key question.

## Decision

- **We keep the hypothesis** as the ordering key of `events`:
  - `PARTITION BY toYYYYMM(local_date)`
  - `ORDER BY (site_id, environment, local_date, name, timestamp)`

  `V2__create_events.sql` stays as it is, and no migration is needed.
- **We add no skip indexes on `name` or `pathname`, and no projection,** now. Neither reduced the rows read by the measured queries, and the projection doubles storage.
- **A new query on raw events filters by `site_id`, `environment` and a `local_date` range.** If it is restricted to event names, it filters on `name` too, so the key can prune.
- **Breakdowns of closed days move to the dimension rollups (Phase 2, issue #90) before sites reach tens of millions of events a month.** Faster raw reads cannot fix them (see [issues.md](../../issues.md), entry 26).
- **The Event Explorer (Phase 3) uses the hypothesis key.** If it needs faster answers than these numbers give, its design measures a projection that keeps `local_date` in its order, for example `(site_id, environment, local_date, timestamp)`. That is an additive change, not a new table.

## Consequences

- No table rewrite before launch, and the key remains the one the queries of Phases 1 and 2 were written for.
- Queries for one event name stay cheap at any site size: custom events, property breakdowns and, later, goals and funnels on raw events.
- The Event Explorer reads more rows than a time-ordered key would. If that becomes a problem, a projection can be added later; it costs storage but needs no data copy.
- Large sites depend on rollups: breakdowns and hourly points over raw events stay outside the stats limits for sites of tens of millions of events a month. Entry 26 of issues.md tracks this together with issue #90.
- The benchmark can be run again with `pnpm benchmark:ordering-key` whenever the workload or the table changes. **Revisit this decision if:**
  - the Phase 3 Event Explorer needs answers faster than the numbers above, or real queries differ from the workload;
  - the table gains a column that most queries filter on;
  - a key change becomes necessary for another reason anyway.
