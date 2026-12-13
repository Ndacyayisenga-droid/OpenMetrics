# 016. The usage ledger is the only basis for billing

- **Status:** Accepted
- **Date:** 2026-12-13
- **Related:** [ARCHITECTURE.md](../ARCHITECTURE.md) sections 0.1 (change 12) and 11; decision 8 in section 21.1 (open); issue #29

## Context

The cloud service will charge by events (Phase 5). The obvious way to count usage, `SELECT count()` on the raw `events` table for a billing period, gives a different answer every time it runs: retention removes old events, customers delete data, late server-side events arrive, and duplicates are cleaned up in rollups. An invoice must not change after it was issued, and a deletion must not reduce what a customer already used.

Usage is also needed before billing exists: on the Billing & Usage page, for plan quotas and for abuse protection (Phase 1).

## Decision

- **Billable events** are accepted events (including `warned`), counted once per `event_id`. Rejected events, duplicates, bot-flagged events and events refused with `503` are not billable. Deleted or expired events stay billable for the period in which they were accepted. Whether non-production environments count is decided before Phase 3 (decision 8; recommendation: counted separately with their own allowance).
- A **daily metering job** runs for each **closed UTC day** (after a grace period of a few hours) and counts distinct `event_id`s by **`received_at`** per site and environment, excluding bots. It writes **immutable** rows to `usage_daily` in PostgreSQL: organization, site, environment, day, accepted, duplicate and rejected counts, and the job run ID.
- Rows for a closed day are never changed; corrections are explicit **adjustment rows** with a reason.
- Before a deletion request runs, the metering job **closes any open day** for the affected site ([ADR 015](015-deletion-lifecycle-and-retention.md)).
- **Reconciliation:** ingest exports a counter of accepted events per site; a daily check compares it with the ledger and alerts above a threshold (for example 0.5%).
- **Billing (Phase 5) reads only the ledger**: periods sum `usage_daily` into `usage_periods`; quotas and limits use the ledger and the plan in force on each day. No billing code reads the `events` table.
- The ledger is kept on site deletion; it contains aggregated counts, no personal data, and serves invoices and the legal retention of billing records.

## Consequences

- Invoices are reproducible and auditable: the same period always sums to the same number, and every change is an explicit adjustment.
- Usage for the current day is not in the ledger yet; quota checks during the day combine the ledger with the in-process counter.
- Using `received_at` means late server-side events count in the period in which they were received, which customers can verify from their own sending logs.
- The metering job is critical: it is idempotent, guarded by a lock ([ADR 012](012-scheduled-tasks-with-database-lock.md)), and alerts when a day stays unclosed.
- Ledger-to-invoice tests in Phase 5 cover rejected, duplicate, deleted and late events and plan changes.
