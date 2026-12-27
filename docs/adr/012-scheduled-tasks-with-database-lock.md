# 012. Scheduled tasks with a database lock first; a PostgreSQL-backed job runner in Phase 4

- **Status:** Accepted
- **Date:** 2026-12-13
- **Related:** [ARCHITECTURE.md](../ARCHITECTURE.md) sections 5.3, 8.4, 9 and 12; issue #28

## Context

Phase 1 needs recurring background work: salt rotation and deletion ([ADR 008](008-visitor-identification.md)), the `events_daily` rollup, usage metering and reconciliation, retention enforcement and the deletion lifecycle. These are periodic, idempotent and few.

During a zero-downtime deploy ([ADR 011](011-docker-compose-zero-downtime.md)) two backend instances run at once, and later there may be several. A task such as salt rotation or metering must not run twice concurrently.

Later phases add work that is triggered by users, takes long and needs retries, progress and visibility: exports, imports, granular deletion, scheduled reports.

Options considered: a message broker with consumers; a job runner from the start; Spring scheduled tasks guarded by a lock.

## Decision

- **Phase 1–3:** background work runs as **Spring `@Scheduled` tasks** inside the backend, each guarded by a **lock in PostgreSQL**, so only one instance runs a given task at a time. The lock is implemented with **ShedLock** (JDBC provider, lock table created by a Flyway migration), with `lockAtMostFor` set per task so a crashed instance cannot hold a lock forever.
- Every task is **idempotent** and safe to re-run (for example the rollup recomputes the last 7 days), logs its start, end and outcome, and reports failures to error tracking.
- Tasks belong to the module that owns the data (`privacy`, `stats`, `usage`) and run in the `all` role in Phase 1; with separate roles they run in `worker` ([ADR 003](003-spring-boot-modular-monolith.md)).
- **Phase 4:** when work beyond simple scheduled tasks arrives, a **PostgreSQL-backed job runner** (chosen in [ADR 021](021-job-runner.md): a small runner of our own) is introduced behind a job boundary ([ADR 006](006-abstractions-around-real-responsibilities.md)), with retries and a visible job history.
- **No message broker for jobs.** Redpanda is reserved for the event stream when its triggers are reached ([ADR 005](005-eventwriter-boundary.md)).

## Consequences

- No extra infrastructure in Phase 1: tasks and their locks live in the application and PostgreSQL that already exist.
- Overlap during deploys and with several instances is safe; a missed run is caught up by the next one because tasks are idempotent.
- Scheduled tasks have no built-in retry queue or history; logs, error tracking and alerts (section 17) cover that until Phase 4.
- Long tasks in the main process can affect API latency; that is the trigger for the worker role (section 12).
- Moving to the job runner in Phase 4 rewrites the scheduling glue, not the task logic, if tasks stay small, idempotent services.
