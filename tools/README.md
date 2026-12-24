# tools

Generators, seeders, golden datasets, benchmarks and load tests.

See [docs/ARCHITECTURE.md](../docs/ARCHITECTURE.md), section 19.2.

| File | Description |
| --- | --- |
| [dev-all.mjs](dev-all.mjs) | `pnpm dev:all`: starts the local services, the backend and the web app (see the root README, "Full stack: one command") |
| [benchmark/](benchmark/README.md) | `pnpm benchmark:ordering-key`: the ClickHouse ordering-key benchmark behind ADR 019 |
| [golden/](golden/README.md) | Golden datasets: events with expected metric values counted by hand, for the backend's golden-dataset tests |
| [geoip-download.mjs](geoip-download.mjs) | `pnpm geoip:download`: downloads the DB-IP country database pinned in the backend image into `services/backend/geoip/` for local runs |
| [uptime.mjs](uptime.mjs) | The uptime check of production, run every five minutes by `.github/workflows/uptime.yml` ([docs/operations.md](../docs/operations.md), "Uptime"); tests: `node --test tools/uptime.test.mjs` |
| [load/](load/README.md) | The baseline load test with k6: `tools/load/run.sh`, or the *Load test* workflow ([docs/capacity.md](../docs/capacity.md)) |
