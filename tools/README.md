# tools

Generators, seeders, golden datasets, benchmarks and load tests.

See [docs/ARCHITECTURE.md](../docs/ARCHITECTURE.md), section 19.2.

| File | Description |
| --- | --- |
| [dev-all.mjs](dev-all.mjs) | `pnpm dev:all`: starts the local services, the backend and the web app (see the root README, "Full stack: one command") |
| [geoip-download.mjs](geoip-download.mjs) | `pnpm geoip:download`: downloads the DB-IP country database pinned in the backend image into `services/backend/geoip/` for local runs |
