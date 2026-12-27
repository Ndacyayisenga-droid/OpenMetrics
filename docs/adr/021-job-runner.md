# 021. A small PostgreSQL job runner of our own, behind the `jobs` module

- **Status:** Accepted
- **Date:** 2026-12-27
- **Related:** [ADR 012](012-scheduled-tasks-with-database-lock.md), [ADR 006](006-abstractions-around-real-responsibilities.md), [ARCHITECTURE.md](../ARCHITECTURE.md) sections 5.3, 9 and 11; issue #335

## Context

ADR 012 kept background work as scheduled tasks with a ShedLock lock until Phase 4, and named a PostgreSQL-backed job runner, "for example JobRunr or db-scheduler, chosen then", for the work Phase 4 brings. That work is user-triggered and long: exports, imports, granular deletions, scheduled reports and emails. Each needs retries with backoff, a recorded outcome, and a job that its owner can see and cancel.

Requirements:
- jobs survive restarts and deploys, where two backend instances run at once;
- several instances never run the same job at the same time;
- a job whose instance stops mid-run runs again;
- the API role enqueues jobs, and the worker role runs them;
- enqueueing can be part of the caller's transaction;
- metrics, and failures reported to error tracking;
- no new infrastructure.

Options considered:
- **JobRunr.** A mature runner with a dashboard. Its open-source edition is LGPL. Several features we would want are in the paid Pro edition: batches, rate limits, and the dashboard's finer controls. It brings its own tables, serialisation of lambdas, and a background server with its own threads. It would also need to support Spring Boot 4 and Jackson 3 in step with our upgrades.
- **db-scheduler.** A small, Apache-2.0 library built on one table. It focuses on recurring and one-time tasks, and we would still write the retry policy, the view of a job's state, and the key-based deduplication.
- **Our own runner on PostgreSQL.** One table, `FOR UPDATE SKIP LOCKED` to claim jobs, and a lease to detect stopped instances. It is a few hundred lines that we own and test, and it has no dependency to keep in step with Spring Boot.

## Decision

We build our own runner in the `jobs` module (`com.openmetrics.jobs`), behind a small published interface:
- `JobQueue` enqueues a `JobRequest` (type, JSON payload, optional key, due time and number of attempts), reads a job's state (`JobInfo`) and cancels a queued job.
- A module runs the jobs of a type with a `JobHandler` bean. Types are unique, lower-case, and at most 63 characters.
- Jobs live in the PostgreSQL table `jobs`. Enqueueing in a transaction makes the job part of it.
- `JobWorker` runs in the worker role. Every `poll-interval` it claims as many due jobs as it has free slots (`concurrency`), with `FOR UPDATE SKIP LOCKED`.
  - A claim is a random token plus a lease (`lease`), which the worker renews while the job runs.
  - A job whose lease lapses is claimed again, and that counts as an attempt. If it was the last attempt, the job fails instead.
- A worker claims only the types it has handlers for, so during a deploy an older instance leaves new job types to the newer one. A type with no handler anywhere stays queued.
- A failed attempt is retried after `retry-delay`, which doubles each time up to `max-retry-delay`, with jitter between half and all of it. The last failure fails the job and is logged as an error, which error tracking reports. The table stores only the exception's class, never its message.
- Handlers must be idempotent: a job can run again after a failure or a lapsed lease.
- A job can carry a key. Enqueueing a key that is taken returns the existing job, so the same work, such as one period of a scheduled export, is enqueued once.
- Finished jobs are deleted after `retention` (30 days) by a scheduled task.
- Metrics: `openmetrics.jobs.duration` (by type and outcome) and `openmetrics.jobs.due`.
- Scheduled tasks stay on ShedLock (ADR 012). A scheduled task that needs retries or history enqueues a job instead.

## Consequences

- No new dependency and no new infrastructure. The runner's behaviour is covered by integration tests against PostgreSQL: retries, failure after the last attempt, lapsed and renewed leases, two workers, a locked row being skipped, keys and cleanup.
- There is no dashboard. A job's state is read through `JobQueue`, and the features that start jobs (exports, imports, deletions) show their own status. Operators see the metrics and the table.
- Polling costs one small indexed query per instance per second when idle.
- A job runs at least once to completion, not exactly once, so idempotent handlers are a rule for reviewers.
- Revisit if we need workflows (jobs that wait for other jobs), rate limits per customer, or throughput beyond what polling one table gives. A library such as JobRunr or db-scheduler can then replace the worker behind `JobQueue` and `JobHandler`.
