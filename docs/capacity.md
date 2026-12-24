# Capacity (Phase 1 baseline)

What one server with the production setup can take: tracking requests and dashboard views per second, their latency, and what runs out first ([#81](https://github.com/Ndacyayisenga-droid/OpenMetrics/issues/81); [ARCHITECTURE.md](ARCHITECTURE.md) section 17, "Capacity"). These numbers are the basis for limits and, at the end of Phase 1, the reliability targets; they are not promised to anyone.

## Method

[`tools/load/`](../tools/load/README.md) starts the production Compose files with production's memory limits and drives them with k6:
- **Ingestion:** tracking requests through Caddy over HTTPS, one page view each, at constant rates. A step passes when every request is accepted with `202`.
- **Dashboard:** views of the overview page against the backend, at constant rates. One view is the eight stats requests the web app sends, in parallel: the aggregate of the range and of the previous range, the daily series, and five breakdowns. The site has 30 days of history.

At each step the test records:
- the rate achieved;
- the median, p95 and p99 latency;
- the requests that failed;
- the iterations k6 could not start (the system answered too slowly);
- each container's CPU and memory.

## Results

### Baseline, 24 December 2026

Load test run [51515300656](https://github.com/Ndacyayisenga-droid/OpenMetrics/actions/runs/51515300656) on a GitHub-hosted runner: 4 vCPUs and 16 GB, like the production VM's 4 vCPUs, with production's memory limits per container (the runner's extra memory is not used). `main` at `3106886`; the history was 3,000,000 events over 30 days, and each step ran 60 s.

**Ingestion**

| Target req/s | Achieved req/s | Median | p95 | p99 | Not accepted | Busiest containers (CPU; 100 % = one core) |
| --- | --- | --- | --- | --- | --- | --- |
| 25 | 25 | 126 ms | 223 ms | 229 ms | 0 % | ClickHouse 15 %, backend 14 %, Caddy 3 % |
| 50 | 50 | 267 ms | 358 ms | 370 ms | 0 % | ClickHouse 35 %, backend 11 %, Caddy 4 % |
| 100 | 98 | 1,063 ms | 1,277 ms | 2,056 ms | 46.6 % (`503`) | backend 47 %, ClickHouse 26 %, Caddy 11 % |
| 200 | 196 | 1 ms | 1,310 ms | 2,069 ms | 73.6 % (`503`) | Caddy 24 %, ClickHouse 24 %, backend 17 % |
| 400 | 392 | 1 ms | 1,324 ms | 1,440 ms | 86.9 % (`503`) | Caddy 49 %, ClickHouse 34 %, backend 26 % |
| 800 | 244 | 10,782 ms | 23,520 ms | 32,907 ms | 82.4 % (`503`, and `502` from Caddy) | ClickHouse 56 %, Caddy 51 %, backend 12 % |

Every accepted event was stored (16,889 accepted, 16,889 in ClickHouse). The median of 1 ms from 200 requests per second on is the immediate `503` of the requests turned away.

**Dashboard views** (eight stats requests each, 30-day range)

| Target views/s | Achieved views/s | View median | View p95 | Request p95 | Failed views | Busiest containers |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | 1.02 | 456 ms | 3,015 ms | 2,248 ms | 0 % | ClickHouse 201 %, backend 5 % |
| 2 | 1.96 | 427 ms | 2,611 ms | 1,179 ms | 0 % | ClickHouse 203 %, backend 12 % |
| 5 | 4.98 | 357 ms | 2,073 ms | 1,011 ms | 0 % | ClickHouse 42 %, backend 7 % |
| 10 | 9.86 | 314 ms | 2,265 ms | 1,142 ms | 0 % | ClickHouse 194 %, backend 8 % |

### What it means

- **Ingestion is capped at about 53 events per second, and the CPUs are not the cause.**
  - At 100, 200 and 400 requests per second the server accepted the same number every time: about 3,200 a minute.
  - Neither the backend nor ClickHouse used more than half a core.
- **The first bottleneck is the backend's ClickHouse connection pool.**
  - Each tracking request waits until ClickHouse has written its asynchronous insert (`wait_for_async_insert = 1`, about 190 ms at this load) and holds a ClickHouse connection meanwhile.
  - The pool has Hikari's default of 10 connections. 10 connections ÷ 0.19 s ≈ 53 requests per second, which is the measured cap.
  - The requests beyond that wait in the ingestion bulkhead (64 at a time) and are then answered `503` with `Retry-After`, as designed. The tracker retries them, so a short peak loses nothing, but a sustained one does.
  - At 800 requests per second, Caddy also starts answering `502`.
- **53 events per second is about 4.6 million a day:** enough for the first customers, not for a large site's peak. Raising the pool to the bulkhead's size is the obvious next step (issues.md, entry 44). It moves the limit to ClickHouse's insert rate and the CPUs, which this run did not reach.
- **Dashboard queries are not the bottleneck at this size.** Ten views per second (80 stats requests per second) of a site with 100,000 events a day all answered, with a view median of about 0.3–0.5 s. ClickHouse used up to two cores. The p95 of 2–3 s comes from the breakdowns of the whole range, which read raw events:
  - no daily rollup had been built in the fresh stack (`DailyRollup` builds closed days hourly);
  - the breakdowns always read raw events (issues.md, entry 26).

  The web app's own rendering comes on top of these times.
- **Not measured:**
  - staging, where the rate limits (50 requests per 10 s per client address) make a test from one machine measure the limits;
  - sustained load over hours (merges, disk);
  - ingestion and dashboard load at the same time.

The limits and targets that follow from this are set at the end of Phase 1 ([ARCHITECTURE.md](ARCHITECTURE.md) section 17).
