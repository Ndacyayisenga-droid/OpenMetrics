# 009. Typed property storage in typed maps

- **Status:** Accepted
- **Date:** 2026-12-13
- **Related:** [ARCHITECTURE.md](../ARCHITECTURE.md) sections 0.1 (change 6), 7.2, 8.2 and 21.3 (question 8); issue #28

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
- The ClickHouse **`JSON` type is benchmarked before Phase 3** against typed maps with realistic multi-tenant data; if it wins, a new ADR supersedes this one.

## Consequences

- Numeric and boolean properties can be aggregated and filtered without casting strings, and types survive into validation and generated SDK types.
- Queries name the map for the type: `props_number['cart.value']`. The query builder hides this behind allow-listed dimensions.
- Numbers are `Float64`: integers are exact only within ±2^53, and the integer/decimal distinction lives in the catalogue and later the schema, not in storage. Larger integers are within the protocol's 64-bit range but lose precision in storage; this is documented.
- A path sent with different types in different events lands in different maps; the catalogue records both and Phase 3 diagnostics report the conflict.
- Changing the storage later (for example to `JSON`) means a migration of the `events` table, which is why the benchmark comes before Phase 3 rather than after.
