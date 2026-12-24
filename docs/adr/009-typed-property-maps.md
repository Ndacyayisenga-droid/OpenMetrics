# 009. Typed property storage in typed maps

- **Status:** Accepted
- **Date:** 2026-12-13
- **Related:** [ARCHITECTURE.md](../ARCHITECTURE.md) sections 0.1 (change 6), 7.2, 8.2 and 21.3 (question 8); issues #28 and #109 (benchmark)

## Context

Custom events carry properties: strings, numbers, booleans, arrays and nested objects (section 7.2). Earlier drafts stored them as `Map(String, String)`, which loses types. That breaks numeric aggregation (sums and averages of `cart.value`), validation against schemas and type generation for SDKs, which are central to the developer-analytics differentiator (Phase 3).

Options considered for ClickHouse:

1. One `Map(String, String)`: simple, untyped.
2. **Typed maps**: one map per value type.
3. The ClickHouse **`JSON` type**: typed dynamic paths per column. With many tenants sending different property names into one table, the number of dynamic paths grows large and performance becomes hard to predict.
4. One column per property: impossible across tenants.

## Decision

- Properties are **flattened** to dotted paths (`cart.coupon`, `cart.value`), at most 3 levels deep and 50 paths per event, and each path is stored in the map that matches its type:

  | Column | Type |
  | --- | --- |
  | `props_string` | `Map(LowCardinality(String), String)` |
  | `props_number` | `Map(LowCardinality(String), Float64)` |
  | `props_bool` | `Map(LowCardinality(String), Bool)` |
  | `props_array` | `Map(LowCardinality(String), Array(String))` |
  | `props_null` | `Array(LowCardinality(String))` (paths sent explicitly as null) |

- Limits and reason codes are those of section 7.2 (`property_limit_exceeded`, `nesting_too_deep`, `invalid_property_name`, `value_truncated`, `invalid_array`, `property_limit_site`, `number_out_of_range`).
- An **observed-properties catalogue** in PostgreSQL records which paths and types were seen per event name and the element type of arrays. Phase 3 builds schemas from it.
- The ClickHouse **`JSON` type was benchmarked before Phase 3** against typed maps with multi-tenant data (#109, below). Typed maps stay.

## Consequences

- Numeric and boolean properties can be aggregated and filtered without casting strings, and types survive into validation and generated SDK types.
- Queries name the map for the type: `props_number['cart.value']`. The query builder hides this behind allow-listed dimensions.
- Numbers are `Float64`: integers are exact only within ±2^53, and the integer/decimal distinction lives in the catalogue and later the schema, not in storage. Larger integers are within the protocol's 64-bit range but lose precision in storage; this is documented.
- A path sent with different types in different events lands in different maps; the catalogue records both and Phase 3 diagnostics report the conflict.
- Changing the storage later (for example to `JSON`) means a migration of the `events` table, which is why the benchmark comes before Phase 3 rather than after.

## Benchmark: typed maps versus the `JSON` type (2026-12-24, #109)

`pnpm benchmark:property-storage` ([tools/benchmark](../../tools/benchmark/README.md#property-storage-benchmark)) loads the same events into the migration's `events` table (`maps`) and into a copy with one `props JSON` column instead of the five property columns (`json`, default settings), on ClickHouse 26.11 in Docker (10 CPUs, 15 GiB). The data is a month of events for 1,003 sites: a large one (2 million events), a medium one (200,000), a small one (10,000) and 1,000 background sites. 60% of the events are custom events with 5 of their site's own 40 property paths and 3 paths every site has, about 40,000 distinct paths in all. Both variants must give the same answers before anything is measured.

**At full scale (12.2 million events) the `JSON` table could not be loaded within 12 GiB of memory**, while `maps` took 34 s to insert and 15 s to merge:

- one insert of all rows into `json` ran out of memory;
- inserting site by site worked, but ClickHouse's background merges of `json` then ran out of memory about halfway through the sites: each merge took about 1.3 GiB for 288,000 rows, against 210 MiB for 110,000 rows of `maps`;
- with merges paused during the inserts, the final merge of `json` ran out of memory.

**At a quarter of the events (3 million, still 1,003 sites and 40,123 paths)** both variants load, and the queries could be measured (5 runs each, medians; [full results](../../tools/benchmark/results/property-storage-2026-12-24-scale-0.25.md)):

| Measure | `maps` | `json` |
| --- | --- | --- |
| One path of the site's own or a shared path: breakdown, sum, filter (30 days) | 3–23 ms | 4–27 ms; reads fewer bytes |
| Event Explorer: the latest 50 events with all their properties (7 days) | 6–8 ms, 5 MiB of memory | 101–224 ms, 305–639 MiB |
| Paths seen per event name, the observed-properties catalogue (7 days) | 4–24 ms, at most 5 MiB | 100–740 ms, up to 3.1 GiB |
| Property columns on disk (compressed) | 15.9 MiB | 43.2 MiB |
| Final merge | 4 s, 854 MiB peak | 96 s, 2.3 GiB peak |

Other findings:

- `JSON` keeps only about 1,500 paths per part as their own subcolumns; the other 39,570 go to shared data. The large site's paths were subcolumns, the small site's were all in shared data, so how a site's queries perform depends on how its traffic compares with other tenants'. That is the unpredictability this ADR expected.
- `JSON` stores a whole number such as 512 as `Int64` and others as `Float64`, so number queries need a cast; dotted names (`cart.value`) become nested objects. Typed maps keep the types the ingest chose.

**Result:** typed maps stay. `JSON` reads slightly fewer bytes for one path, but reading whole property sets, which the Event Explorer and the catalogue do, is 17–54 times slower and needs hundreds of megabytes to gigabytes of memory, and loading and merging do not fit in 12 GiB at our multi-tenant scale. Revisit only if a future ClickHouse version stores many sparse paths without this cost, or if properties move to per-tenant tables; either would need a new ADR.
