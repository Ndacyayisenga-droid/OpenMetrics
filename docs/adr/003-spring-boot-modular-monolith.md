# 003. Java 25 and Spring Boot: one modular monolith with roles

- **Status:** Accepted
- **Date:** 2026-12-13
- **Related:** [ARCHITECTURE.md](../ARCHITECTURE.md) sections 0.2, 5.1–5.3 and 12; decision 3 approved in issue #1; issue #27

## Context

The backend serves the Management and Stats APIs, receives tracking events and runs background jobs (rollups, metering, retention, deletion). Earlier drafts planned separate `api` and `ingest` services from the start. For one developer, two services double deployment, monitoring and release work before there is any load that needs them.

Ingestion does have different characteristics from the dashboard API: it is public, high-volume and latency-sensitive, and at some point it may need to scale or deploy separately.

The language and framework need mature security (OIDC resource server), data access for PostgreSQL and ClickHouse, migrations, observability and a long support horizon.

## Decision

- The backend is **one Spring Boot application** (`services/backend`), written in **Java 25** (LTS) on **Spring Boot 4**, built with **Maven** (wrapper in the repository).
- It is a **modular monolith** built with **Spring Modulith**: `ingest`, `identity`, `organizations`, `sites`, `stats`, `usage`, `privacy` and `audit` in Phase 1, more in later phases. Modules talk only through published interfaces; `ModuleBoundaryTests` fail the build on a violation, and the module overview is generated into `services/backend/docs/modules.md`.
- The application starts with a **role** (`openmetrics.role`): `all` (Phase 1), `app`, `ingest` or `worker`. Each role enables only its modules.
- The **ingest module is kept extractable**: its own path prefix (`/t/v1`), thread pool, limits, configuration namespace and tests; it depends on other modules only through the named interfaces `sites :: tracking-keys` and `privacy :: salts`, and writes events only through `EventWriter` ([ADR 005](005-eventwriter-boundary.md)). It shares no transactions with other modules.
- Ingestion runs separately (same image, `role=ingest`) when any trigger in section 5.3 is met: ingestion load hurts dashboard latency, different scaling needs, a different availability target or deploy cadence, or the introduction of Redpanda.

## Consequences

- Phase 1 operates one backend container: one deploy, one set of logs, one health check.
- Extracting ingestion is a deployment change (run the image twice and route `/t/v1`), not a rewrite, as long as the boundary tests stay green.
- Module boundaries must be kept by discipline and tests; a shortcut between modules fails `ModuleBoundaryTests`.
- In `all`, ingestion and the dashboard share a JVM; the bulkhead (own thread pool and limits) limits interference until the triggers justify separation.
- Java 25 and Spring Boot 4 are recent; library support is checked when dependencies are added.
