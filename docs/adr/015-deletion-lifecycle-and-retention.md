# 015. Deletion lifecycle and retention enforcement

- **Status:** Accepted
- **Date:** 2026-12-13
- **Related:** [ARCHITECTURE.md](../ARCHITECTURE.md) sections 0.1 (change 8), 9 and 13.3 (item 7); decisions 5 and 6 approved in issue #1; issue #29

## Context

Customers must be able to rely on two things: old data expires on schedule, and data they ask us to delete is really gone. ClickHouse `TTL` removes data lazily, not immediately; ClickHouse deletes are mutations that rewrite data parts; and deleting raw events alone leaves sessions, rollups, diagnostics, caches, exports and backups behind.

Retention and deletion are different: retention is a policy applied to everyone on a schedule; deletion is a request by a customer with a scope, an owner and a deadline.

## Decision

**Retention expiry** (section 9.1):

- Phase 1: one default retention of **24 months** (decision 5). ClickHouse `TTL` on `local_date` with monthly partitions and `ttl_only_drop_parts` drops expired partitions; the query layer hides data older than the retention period, so expired data is invisible immediately even if physically removed up to a month later.
- Phase 4: per-site retention enforced by a daily job that deletes expired data in batches across raw events, sessions, rollups and diagnostics; the table TTL stays as a safety net at the maximum retention any plan allows.
- Retention runs are logged per run, not as deletion requests.

**Customer-requested deletion** (section 9.2), from Phase 1 for sites and accounts, granular from Phase 4:

- Every deletion is a **deletion request** with states `requested → scheduled → running → verifying → completed`, or `failed` (retried, then escalated) or `cancelled` (only before `running`).
- A request has **one task per store** (`deletion_tasks`): PostgreSQL rows (site and keys disabled at request time), ClickHouse `events`, `sessions`, rollups and diagnostics (batched daily `DELETE` mutations), query caches, exports in object storage. The **usage ledger is kept** (aggregated, no personal data; [ADR 016](016-usage-ledger.md)). **Backups are not edited**; deleted data ages out with them.
- **Verification:** after the mutations finish, a query confirms that no rows match the deletion predicate in any table; only then is the request `completed`.
- **Audit:** who requested it, the scope, each task's result, the verification and the completion time.
- **Guarantee** (decision 6): invisible in the product immediately, deleted from live systems within **7 days**, gone from backups within the **30-day** backup retention.
- **Restores:** a copy of the deletion journal is written to append-only object storage separate from database backups; after a restore, requests completed after the backup's timestamp are applied again (restore runbook).

**Every new data store or derived table** must join this lifecycle before it ships (definition of done, section 13.3, item 7).

## Consequences

- The deletion guarantee can be tested: an integration test creates data in every store, deletes the site and verifies that nothing matches.
- Daily batching of ClickHouse mutations keeps their cost down but means physical deletion takes up to a day or more; the product hides the data immediately.
- The deletion and retention jobs are scheduled tasks ([ADR 012](012-scheduled-tasks-with-database-lock.md)) and need monitoring and alerts on `failed` requests.
- Downloaded exports are outside our control; the documentation says so.
- Adding a store (for example Valkey or Redpanda in Phase 6) means adding its deletion task and verification query in the same change.
