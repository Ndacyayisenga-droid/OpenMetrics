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

Not measured yet: the first run follows once the load test is on `main`, where the *Load test* workflow can be started by hand.
