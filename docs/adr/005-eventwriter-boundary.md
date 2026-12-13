# 005. EventWriter boundary: direct asynchronous inserts with acknowledgement

- **Status:** Accepted
- **Date:** 2026-12-13
- **Related:** [ARCHITECTURE.md](../ARCHITECTURE.md) sections 0.2, 5.4, 7.3 and 12; decision 2 approved in issue #1; issue #27

## Context

The ingest module validates and enriches events and then has to store them. Earlier drafts put a message broker (Kafka/Redpanda) between ingestion and ClickHouse from the start and promised "no data loss for accepted events". A broker adds a cluster to run and monitor, and a single node cannot honour that promise anyway.

What the product needs in Phase 1 is a guarantee it can test: `202 Accepted` means the event was validated and stored (decision 2 in section 0.2). Later, ingestion may need to keep accepting events while ClickHouse is down, or feed several consumers, which is what a durable log is for.

## Decision

- Events leave the ingest module only through one interface, **`EventWriter`**, in the ingest module. It is the event-storage boundary; nothing else in ingestion knows how events are stored.
- The Phase 1 implementation writes **directly to ClickHouse with asynchronous inserts and waits for the flush** (`async_insert=1, wait_for_async_insert=1`), so the server batches small inserts and ingestion still knows the outcome.
- `202 Accepted` is returned only after `EventWriter.write` succeeds. If storage is unavailable, ingestion returns **`503` with `Retry-After`** and accepts nothing from that request. It does **not** buffer events in memory, because an event acknowledged with `202` and lost on restart would break the definition of accepted (section 7.3).
- **Redpanda** is introduced behind `EventWriter` only when a trigger in section 12 is reached: ingestion must keep accepting during ClickHouse outages, volume exceeds what direct inserts handle, or several independent consumers need the stream. The worker role then becomes the consumer.

## Consequences

- Fewer moving parts in Phase 1, and the meaning of "accepted" is testable end to end.
- During a ClickHouse outage or a non-zero-downtime deploy, events are rejected with `503`; browsers lose them (best-effort), server SDKs retry. Zero-downtime deploys are therefore a Phase 1 requirement.
- Durability is bounded by a single ClickHouse node and the backup schedule until replication or a durable log arrives (Phase 6); the documentation says so.
- Introducing Redpanda later changes one implementation and the meaning of "stored" (written to the log), not the ingest module's code paths or the protocol.
