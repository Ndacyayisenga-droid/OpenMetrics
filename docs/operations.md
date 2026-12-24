# Operations (Phase 1)

How production tells us something is wrong: error tracking, uptime checks, structured logs, metrics and alerts ([#78](https://github.com/Ndacyayisenga-droid/OpenMetrics/issues/78); [ARCHITECTURE.md](ARCHITECTURE.md) section 17). None of it records a visitor's IP address, request headers or anything else about the people on tracked sites.

## Error tracking

The backend and the web app send their server errors to one Sentry-compatible project: Sentry itself, or a self-hosted GlitchTip. Both speak Sentry's envelope protocol directly, without a Sentry SDK.

- **Backend:** every log line at level ERROR, with its exception, goes to the project (`com.openmetrics.operations.ErrorTrackingAppender`). The events are tagged `service=backend`.
- **Web app:** errors while rendering, in route handlers, server actions and the proxy go to the project (`onRequestError` in `apps/web/src/instrumentation.ts`, `src/lib/error-tracking.ts`). The events are tagged `service=web`.
- **Alerts:** the operational alerts below go to the same project, as warnings.

**What an event holds:** the message, the exception and its causes with stack frames, the environment, the release (the commit SHA of the image), the backend's request ID, and for the web app the route pattern (for example `/app/(app)/websites/[siteId]/settings`, never the path a person opened), the route type and the method. Email and IP addresses in messages become `[email]` and `[ip]`. An event never holds a user, request headers, cookies, a query string, the client address or the server's host name.

**Limits:** each process sends at most 30 events a minute; the rest stay in the logs only. Sending never blocks a request, and a tracker that is down costs one warning in the log.

**Browser errors are not reported:** that would send dashboard users' addresses to the error tracker.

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

## Logs

Every container logs to Docker's `json-file` driver, five files of 10 MB each.

- **Backend:** one JSON object per line, in Elastic Common Schema (`LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs`). The fields include `@timestamp`, `log.level`, `log.logger`, `message`, `service.name`, `request_id` (the ID the backend returns in `X-Request-Id` and in problem details) and, for errors, `error.type`, `error.message` and `error.stack_trace`. No client address is logged.
- **Caddy:** JSON access log without client addresses or headers (docs/production.md, "Privacy at the proxy").
- **Web app:** Next.js's plain text output.

To find the log lines of a failed request from its `X-Request-Id`:

```sh
docker logs openmetrics-prod-blue-backend-1 2>&1 | jq -c 'select(.request_id == "<id>")'
```

## Metrics

The backend exposes Spring Boot's metrics at `/actuator/metrics` (Docker network only), for example:

```sh
cd /opt/openmetrics
docker compose -f docker-compose.prod.yml --env-file /etc/openmetrics/prod.env exec caddy \
  wget -qO- 'http://backend-<color>:8080/actuator/metrics/openmetrics.ingest.events?tag=outcome:rejected'
```

| Metric | What it counts |
| --- | --- |
| `http.server.requests` | Requests by `uri`, `method` and `status`, with durations |
| `openmetrics.ingest.events` | Received events by `outcome`: `stored`, `bot`, `retried` (duplicates of stored events) and `rejected` |
| `openmetrics.usage.reconciliation.deviations` | Days where the usage ledger and ClickHouse disagree |
| `jvm.*`, `process.*`, `disk.*`, `hikaricp.*` | The JVM, the process, the disk and the database pool |

The counters start at zero when the backend starts. There is no Prometheus endpoint and no dashboard yet.

## Alerts

Every five minutes the backend compares its metrics with five minutes earlier (`com.openmetrics.operations.OperationalAlerts`). Each alert is logged as a WARN and sent to error tracking as a warning, grouped by its name, and repeats every five minutes while the condition holds.

| Alert | Fires when | Setting (`OPENMETRICS_OPERATIONS_…`) |
| --- | --- | --- |
| `tracking_unavailable` | More than 1 % of tracking requests were answered 503 (the databases or the queue could not take them) | `UNAVAILABLE_RATE` |
| `events_rejected` | More than 10 % of received events were rejected | `REJECTION_RATE` |
| `events_duplicated` | More than 5 % of received events were retries of stored events | `DUPLICATE_RATE` |
| `ledger_deviation` | The usage reconciliation found a day where the ledger and ClickHouse disagree | — |
| `disk_usage` | The server's disk is more than 85 % full (checked at every run) | `DISK_USAGE` |

The rate alerts need at least 100 tracking requests or events in the five minutes (`MIN_TRACKING_REQUESTS`), so a handful of bad requests on a quiet night do not page anyone. The interval is `ALERT_INTERVAL` (default `5m`). The first run after a start only takes the baseline.

**What to do:**
- `tracking_unavailable`: check the health of PostgreSQL and ClickHouse and the backend's log for the cause of the 503s.
- `events_rejected`: the log says why events were rejected. A broken tracker release, a site sending a malformed body or a site over its quota are the usual causes.
- `events_duplicated`: trackers are retrying stored events, which usually means responses are not reaching them (timeouts at the proxy or the network).
- `ledger_deviation`: see the usage module's log for the site and day, and [ARCHITECTURE.md](ARCHITECTURE.md) section 10.
- `disk_usage`: remove old images (`docker image prune -a --filter until=168h`), check the size of the ClickHouse backups volume, or grow the disk.
