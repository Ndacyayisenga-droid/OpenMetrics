# 014. Delivery guarantees: accepted means stored, no exactly-once claim

- **Status:** Accepted
- **Date:** 2026-12-13
- **Related:** [ARCHITECTURE.md](../ARCHITECTURE.md) sections 0.2, 7.3–7.7 and 17; decision 2 approved in issue #1; [ADR 005](005-eventwriter-boundary.md); issue #29

## Context

Customers decide whether to trust an analytics product by what it promises about their events. Earlier drafts promised "no data loss for accepted events" on a single ClickHouse node, which no single node can guarantee, and treated ClickHouse batch deduplication as if it were event-level deduplication.

Events arrive over two very different channels: browsers, which may close the tab at any moment and cannot always read the response, and server SDKs, which can retry. A useful guarantee must be precise per channel and testable.

## Decision

**Accepted means stored.** An event is accepted when it passed validation and ClickHouse confirmed the insert (asynchronous insert with `wait_for_async_insert=1`). Only then does it count in `accepted` of the `202` response. Every event in a request is either accepted (possibly with warnings) or rejected with a reason code; a batch can be partially accepted ([ADR 013](013-problem-details-reason-codes.md)).

**Storage unavailable means `503`.** If ClickHouse cannot confirm the insert, ingestion returns `503` with `Retry-After`, accepts nothing from that request and buffers nothing in memory.

**Durability is stated per phase** (section 7.3):

| Phase | Accepted events are protected against | Not protected against |
| --- | --- | --- |
| 1–5 | Backend restarts after acknowledgement; client retries | Loss of the ClickHouse disk or host since the last backup (recovery point up to 24 hours with nightly backups) |
| 6, with Redpanda (`acks=all`) or ClickHouse replication (`insert_quorum`) | Single-node failures; with Redpanda, ClickHouse outages | Loss of the whole cluster or region beyond backups |

**Delivery per channel:**

- **Browsers: best-effort.** `fetch` with `keepalive` and up to 3 retries with the same `event_id` on network errors, `429` and `503` while the page is open; `sendBeacon` when the page is hidden or closed, whose outcome is unknown. No persistent queue on the device. Ad blockers and closed tabs lose events.
- **Server SDKs (Phase 3): at-least-once while the process runs.** Retries with exponential backoff and jitter on network errors, `5xx` and `429`, honouring `Retry-After`; never on `400`, `413` or `422`. A bounded in-memory buffer drops the oldest events when full and reports it.

**Duplicates:** every event carries an `event_id` (UUIDv7) reused on retries. Ingest skips `event_id`s accepted in the last 15 minutes on the same instance; metrics and rollups count distinct `event_id`s; a daily job measures the remaining duplicate rate. ClickHouse block deduplication is not relied on. **There is no exactly-once claim.**

**Zero-downtime deploys** ([ADR 011](011-docker-compose-zero-downtime.md)) keep ingestion available during releases.

## Consequences

- The guarantee is testable end to end: integration tests stop ClickHouse and expect `503` with nothing stored, and retry tests expect one counted event.
- During a ClickHouse outage events are refused; browsers lose them, SDKs retry. The documentation and later the SLA say so.
- The 24-hour recovery point remains until more frequent incremental backups, replication or Redpanda arrive; each changes this table and needs an ADR.
- Abuse controls (section 7.7) reduce spoofed browser traffic but cannot authenticate it; the documentation does not claim otherwise.
- Customer-facing wording must match this ADR; "no data loss" and "exactly once" are not used.
