# 004. ClickHouse for analytics, PostgreSQL for transactional data

- **Status:** Accepted
- **Date:** 2026-12-13
- **Related:** [ARCHITECTURE.md](../ARCHITECTURE.md) sections 8, 9 and 12; [db/README.md](../../db/README.md); issue #27

## Context

Open Metrics stores two very different kinds of data:

- **Events:** append-mostly, very high volume, queried by aggregation over time ranges and dimensions for one site at a time (visitors, pageviews, top pages, sources). Queries must stay fast on hundreds of millions of rows.
- **Transactional data:** users, organizations, memberships, sites, tracking keys, salts, the usage ledger, deletion requests and the audit log. Small, relational, needs constraints, transactions and strong consistency.

A single general-purpose database would either make aggregation slow and expensive at volume or make relational integrity awkward. Options for events included PostgreSQL with extensions (TimescaleDB, partitioning), ClickHouse and managed warehouses.

## Decision

- **ClickHouse** (single node in Phase 1) stores events and the derived rollups. Its ordering key starts with `site_id`; the exact key is a benchmarked hypothesis (ADR 019). TTL is a safety net for retention, not the deletion mechanism (section 9).
- **PostgreSQL** stores all transactional data, including the usage ledger and salts.
- Both schemas are versioned with **Flyway** in `db/postgres` and `db/clickhouse`, applied by the backend on startup, and evolve with **expand → migrate → contract** so each release works with the previous schema.
- The backend talks to both directly; there is no cross-database transaction. Data that must agree across stores (for example deletion) is coordinated by explicit lifecycle tasks (section 9.2).
- Local development and integration tests run both in containers (`deploy/docker-compose.yml`, Testcontainers).

## Consequences

- Fast aggregation at volume with compression suited to event data; replication and sharding can be added later without a schema redesign if the key starts with `site_id`.
- Two databases to operate, back up, monitor and upgrade from Phase 1.
- ClickHouse is not transactional and deletes are mutations; deletion and correction need the explicit lifecycle in section 9 rather than `DELETE` in a transaction.
- Every query must be scoped by `site_id` taken from the authorization result, never from the request (section 5.5).
- Migrations for ClickHouse rely on the community Flyway plugin; its compatibility is checked when Flyway is upgraded.
