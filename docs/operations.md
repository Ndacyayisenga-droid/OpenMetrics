# Operations (Phase 1)

How production tells us something is wrong: error tracking, uptime checks, structured logs, metrics, dashboards and alerts ([#78](https://github.com/Ndacyayisenga-droid/OpenMetrics/issues/78); [ARCHITECTURE.md](ARCHITECTURE.md) section 17). None of it records a visitor's IP address, request headers or anything else about the people on tracked sites.

What to do when something breaks, and the on-call expectations, are in [runbooks.md](runbooks.md).

## Error tracking

The backend and the web app send their server errors to one Sentry-compatible project: Sentry itself, or a self-hosted GlitchTip. Both speak Sentry's envelope protocol directly, without a Sentry SDK.

- **Backend:** every log line at level ERROR, with its exception, goes to the project (`com.openmetrics.operations.ErrorTrackingAppender`). The events are tagged `service=backend`.
- **Web app:** errors while rendering, in route handlers, server actions and the proxy go to the project (`onRequestError` in `apps/web/src/instrumentation.ts`, `src/lib/error-tracking.ts`). The events are tagged `service=web`.
- **Dashboard browsers:** uncaught errors, unhandled promise rejections and errors caught by a page's error boundary in a signed-in user's browser are posted to the web app (`POST /client-errors`, `src/lib/browser-errors.ts`), which sends them on from the server, so the tracker never sees the user's address. The events are tagged `service=web-browser` and `source` (`error`, `unhandledrejection` or `boundary`). A page sends at most 5 reports, and the same error once; errors of server-rendered pages are already reported by the server and are not sent again.
- **Alerts:** these are Prometheus rules emailed by Alertmanager (see "Alerts" below); they no longer go to error tracking.

**What an event holds:** the message, the exception and its causes with stack frames, the environment, the release (the commit SHA of the image), the backend's request ID, and for the web app the route pattern (for example `/app/(app)/websites/[siteId]/settings`, never the path a person opened), the route type and the method. Email and IP addresses in messages become `[email]` and `[ip]`. A browser event holds the error's type, scrubbed message and stack frames, each named by its script's path (`/_next/static/...`) without origin or query string. An event never holds a user, request headers, cookies, a query string, the page a person opened, a user agent, the client address or the server's host name.

**Limits:** each process sends at most 30 events a minute, browser errors included; the rest stay in the logs only (browser errors are dropped). Sending never blocks a request, and a tracker that is down costs one warning in the log.

### Setting it up

1. Create a project in Sentry (EU region) or in a GlitchTip instance and copy its DSN, which looks like `https://<key>@errors.example.com/1`.
2. Add `ERROR_TRACKING_DSN=<the DSN>` to `/etc/openmetrics/prod.env` ([`deploy/prod.env.example`](../deploy/prod.env.example)). The next deploy turns error tracking on in both services. The backend logs `Error tracking is on` when it starts.
3. Send a test error from the server. In the tracker, an event "Error tracking test" with an `IllegalStateException` arrives within a minute.

   ```sh
   cd /opt/openmetrics
   docker compose -f docker-compose.prod.yml --env-file /etc/openmetrics/prod.env exec caddy \
     wget -qO- --header 'Content-Type: application/json' --post-data '' \
     http://backend-<color>:8080/actuator/errortracking
   ```

   `<color>` is the live color, which `caddy/active.caddy` names (`import routes blue` or `green`). The endpoint answers `{"enabled":true}`; it is reachable only on the Docker network, like the rest of `/actuator`. Only production exposes it and `/actuator/metrics` (`MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE` in `docker-compose.prod-app.yml`); elsewhere, staging included, where the backend is public, the backend exposes `/actuator/health` only.

Without a DSN everything stays in the logs.

## Uptime

[`.github/workflows/uptime.yml`](../.github/workflows/uptime.yml) runs [`tools/uptime.mjs`](../tools/uptime.mjs) every five minutes against the origin in the repository variable `UPTIME_URL` (Settings → Secrets and variables → Actions → Variables), for example `https://open-metrics.com`. Nothing runs while it is unset.

| Check | Up when |
| --- | --- |
| Dashboard | `GET /login` answers 200 |
| Tracking endpoint | `POST /t/v1/events` without a tracking key answers anything but a server error. A 400, 403 or 429 comes from the backend; a 502, 503 or 504 from Caddy means the backend is down |

Each check has 10 seconds. While a check fails, the workflow keeps one open issue titled "Uptime alert: `<origin>` is down", with the results, which notifies everyone watching the repository. The run that opens it fails, which also mails whoever last changed the workflow; later runs stay green while the issue is open, and the first passing run closes it with a comment.

To check by hand: `node tools/uptime.mjs https://open-metrics.com`. Its tests (`node --test tools/uptime.test.mjs`) run in the workflow on pull requests that change it.

GitHub runs scheduled workflows on a best-effort basis: a run can start minutes late, and GitHub turns schedules off in repositories without activity for 60 days.

**When the alert fires:**
1. On the server, run `docker ps -a --filter name=openmetrics-prod`: is a container restarting, unhealthy or stopped?
2. Read the logs of the failing service (next section).
3. If the last deploy caused it, deploy the previous release ([production.md](production.md), "Deploying from GitHub").

## Status page

There is no public status page yet: it was part of the website that was removed ([issues.md](../issues.md), entry 101). Until a new website has one, tell affected customers by email when a component is down for more than a few minutes.

## Logs

Every container logs to Docker's `json-file` driver, five files of 10 MB each.

- **Backend:** one JSON object per line, in Elastic Common Schema (`LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs`). The fields include `@timestamp`, `log.level`, `log.logger`, `message`, `service.name`, `request_id` (the ID the backend returns in `X-Request-Id` and in problem details) and, for errors, `error.type`, `error.message` and `error.stack_trace`. No client address is logged.
- **Caddy:** JSON access log without client addresses or headers (docs/production.md, "Privacy at the proxy").
- **Web app:** with `LOG_FORMAT=ecs` (production and staging), one JSON object per line in the same schema: `@timestamp`, `log.level`, `log.logger` (`web`), `service.name` (`openmetrics-web`), `message` and, for a logged error, `error.type`, `error.message` and `error.stack_trace`. The lines Next.js prints while it starts, before the server's own code runs, stay plain text; filter them out with `jq -cR 'fromjson? // empty'`. The web app has no request IDs of its own. Without `LOG_FORMAT`, as in development, the output is Next.js's plain text.

To find the log lines of a failed request from its `X-Request-Id`:

```sh
docker logs openmetrics-prod-blue-backend-1 2>&1 | jq -c 'select(.request_id == "<id>")'
```

## Metrics

The backend exposes Spring Boot's metrics through the actuator, which only the Docker network reaches: on Coolify on its own port, 9090 (`MANAGEMENT_SERVER_PORT`), because the backend's domain is public there; on the target VM on port 8080, which Caddy does not route. `/actuator/prometheus` is what Prometheus scrapes. To read one by hand on Coolify, open a terminal in the `prometheus` container (Coolify → *openmetrics-production* → *Terminal*) and run:

```sh
wget -qO- http://backend:9090/actuator/prometheus | grep openmetrics_ingest_events_total
```

| Metric (Prometheus name) | What it counts |
| --- | --- |
| `http_server_requests_seconds` | Requests by `uri`, `method` and `status`, with durations in latency buckets (25 ms to 10 s) |
| `openmetrics_ingest_events_total` | Received events by `outcome`: `stored`, `bot`, `retried` (duplicates of stored events) and `rejected` |
| `openmetrics_usage_reconciliation_deviations_total` | Days where the usage ledger and ClickHouse disagree |
| `openmetrics_job_duration_seconds` | Job runs by `task` (the job's name; Spring's tag `job`, renamed by Prometheus) and `outcome`, with durations |
| `openmetrics_stats_requests_total` | Answered Stats API requests by `report` (the endpoint), `dimension`, `range` and `compare`: allow-listed names only, never a site or a value ([validation/phase-2.md](validation/phase-2.md)) |
| `openmetrics_stats_filters_total` | The filters of answered Stats API requests by `field` (the filter's dimension; never its value) |
| `jvm_*`, `process_*`, `disk_*`, `hikaricp_*` | The JVM, the process, the disk and the database pool |

The counters start at zero when the backend starts; Prometheus' `rate()` and `increase()` handle the restarts.

## Monitoring

Production runs Prometheus, Alertmanager and Grafana next to the application ([`deploy/monitoring`](../deploy/monitoring), services in [`docker-compose.coolify-production.yml`](../deploy/docker-compose.coolify-production.yml)). Their images carry the configuration, so a deploy is all a change needs.

- **Prometheus** scrapes the backend every 30 seconds, keeps 15 days (at most 2 GB) and evaluates the alert rules ([`alerts.yml`](../deploy/monitoring/alerts.yml)). It has no domain.
- **Grafana** at https://grafana.open-metrics.com: user `admin`, password `SERVICE_PASSWORD_GRAFANA` in Coolify's environment variables. Sign-up and anonymous access are off. The folder *Open Metrics* holds four dashboards, read-only in Grafana because they come from the repository:
  - *Ingest*: events per minute by outcome, tracking requests by status, the rejected, retried and 503 shares with their alert thresholds, tracking latency, and the alerts that fire now;
  - *Queries*: the stats API's p95 duration, requests and errors by endpoint (each endpoint runs the ClickHouse queries), all API requests, the database pool, the JVM heap and the disk;
  - *Jobs*: runs per hour by job and outcome, average and longest durations, and failed runs in the last 24 hours;
  - *Usage*: which reports, breakdowns, filters, ranges and comparisons the stats API answered in the time range (14 days by default), for the Phase 2 usage review ([validation/phase-2.md](validation/phase-2.md)).
- **Changing a dashboard:** edit [`grafana/dashboards.py`](../deploy/monitoring/grafana/dashboards.py), run `python3 deploy/monitoring/grafana/dashboards.py deploy/monitoring/grafana/dashboards` and commit both. The *Monitoring* workflow checks that they match, tests the alert rules (`promtool test rules`) and checks the configurations.
- **Alertmanager** sends the alerts by email (below). It has no domain.

## Alerts

Prometheus evaluates the rules in [`deploy/monitoring/alerts.yml`](../deploy/monitoring/alerts.yml) every 30 seconds (tests: [`alerts.test.yml`](../deploy/monitoring/alerts.test.yml)), and Alertmanager emails firing alerts to `ALERTS_EMAIL_TO` through Brevo, with the SMTP settings Zitadel uses (`SMTP_HOST`, `SMTP_USER`, `SMTP_PASSWORD`), and again when they are resolved. An alert that keeps firing is repeated every 4 hours. Without `ALERTS_EMAIL_TO` the alerts only show in Grafana (*Ingest* → *Firing alerts*) and in Prometheus. To turn on email: set `ALERTS_EMAIL_TO` to the address that should receive them in Coolify's environment variables and redeploy.

| Alert | Fires when |
| --- | --- |
| `tracking_unavailable` | More than 1 % of tracking requests in the last 5 minutes were answered 503 (the databases or the queue could not take them) |
| `events_rejected` | More than 10 % of received events in the last 5 minutes were rejected |
| `events_duplicated` | More than 5 % of received events in the last 5 minutes were retries of stored events |
| `ledger_deviation` | The usage reconciliation found a day where the ledger and ClickHouse disagree (fires for an hour) |
| `disk_usage` | The disk the backend writes to is more than 85 % full, for 10 minutes |
| `backend_down` | Prometheus has not reached the backend for 5 minutes |
| `job_failed` | A job run failed in the last hour |

The rate alerts need at least 100 tracking requests or events in the 5 minutes, so a handful of bad requests on a quiet night do not page anyone. To change a threshold, change the rule and its test in the same pull request.

**What to do:**
- `tracking_unavailable`: check the health of PostgreSQL and ClickHouse and the backend's log for the cause of the 503s.
- `events_rejected`: the log says why events were rejected. A broken tracker release, a site sending a malformed body or a site over its quota are the usual causes.
- `events_duplicated`: trackers are retrying stored events, which usually means responses are not reaching them (timeouts at the proxy or the network).
- `ledger_deviation`: see the usage module's log for the site and day, and [ARCHITECTURE.md](ARCHITECTURE.md) section 10.
- `disk_usage`: remove old images (`docker image prune -a --filter until=168h`), check the size of the ClickHouse backups volume, or grow the disk.
- `backend_down`: see "When the alert fires" under Uptime: the same checks apply.
- `job_failed`: the backend log has the error on the line `Job <name> run <id> failed`. Jobs are idempotent and the next run tries again; a job that keeps failing (the rollups, usage metering) leaves its data behind until it is fixed.
