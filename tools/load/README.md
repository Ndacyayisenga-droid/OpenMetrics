# Load test

The baseline load test of the single-node setup (issue #81). The results and what they mean are in [docs/capacity.md](../../docs/capacity.md).

`run.sh` starts the production Compose files on the machine it runs on, with production's memory limits:
- Caddy, PostgreSQL, ClickHouse, the web app and the backend, through `deploy/deploy.sh`;
- a stand-in identity provider (`issuer.mjs`);
- tracking rate limits raised, so the limits do not hide the capacity.

Then it:
1. creates a user and a site through the API, as a new customer would (`setup.mjs`);
2. gives the site 30 days of history in ClickHouse (`seed.sql`, default 3,000,000 events), so dashboard queries read a realistic amount of data;
3. runs k6 at a series of constant rates, one step per rate:
   - **Ingestion** (`ingest.js`): tracking requests through Caddy over HTTPS, one page view each, as the tracker sends them.
   - **Dashboard** (`dashboard.js`): dashboard views against the backend, each the eight stats requests of the overview page sent in parallel. The web app adds its own rendering on top of this.
4. Halfway through each step, records every container's CPU and memory (`docker stats`), which shows the first bottleneck;
5. writes `report.md` (`report.mjs`) with these columns for each step:
   - achieved rate, median, p95 and p99 latency;
   - failed requests;
   - dropped iterations (k6 could not start requests fast enough, because the system answered too slowly);
   - the busiest containers.

## Running it

In GitHub Actions: *Actions* → *Load test* → *Run workflow*, with the rates to try. The report appears in the job summary; the raw k6 summaries and docker stats are the `load-results` artifact. Pull requests that change these files run a short version, which must have every request accepted, every event stored and every view answered (`check.mjs`).

Locally, with Docker, Node.js and ports 80 and 443 free:

```sh
docker build -f services/backend/Dockerfile -t openmetrics-backend .
docker build -f apps/web/Dockerfile -t openmetrics-web .
INGEST_RATES="250 500 1000" DASHBOARD_RATES="1 2 5" tools/load/run.sh
```

| Setting | Default | Meaning |
| --- | --- | --- |
| `INGEST_RATES` | `250 500 1000 2000 4000` | Tracking requests per second, one step each; empty skips ingestion |
| `DASHBOARD_RATES` | `1 2 5 10` | Dashboard views per second, one step each; empty skips the dashboard |
| `DASHBOARD_RANGE` | `30d` | The range the views ask for |
| `SEED_EVENTS` | `3000000` | Events of history for the site, over the 30 days before today |
| `STEP_SECONDS` | `60` | Length of each step |
| `OUT_DIR` | `load-results` | Where the results go |

It uses production's Compose project names, so never run it on the production server.

## Against staging or production

The k6 scripts work against any deployment:
- `ingest.js` needs the origin's `INGEST_URL` and a site's `TRACKING_KEY`;
- `dashboard.js` needs `API_URL` and a token at `TOKEN_URL`, which only the stand-in issuer provides. Against a real deployment, measure the dashboard through the web app instead.

The tracking rate limits apply there: 50 requests per 10 seconds per client address, and 1,000 per tracking key. A test from one machine therefore measures the limits, not the capacity, unless they are raised for the test (`INGEST_RATE_LIMIT_PER_CLIENT`, `INGEST_RATE_LIMIT_PER_KEY`).

```sh
docker run --rm -v "$PWD/tools/load:/load:ro" -v "$PWD/load-results:/out" \
  -e INGEST_URL=https://staging.open-metrics.com/t/v1/events -e TRACKING_KEY=om_pk_... -e RATE=5 -e DURATION=60s \
  grafana/k6:2.4.0 run /load/ingest.js
```

The site must allow the hostname `load.example`, which the requests use as their page and Origin.
