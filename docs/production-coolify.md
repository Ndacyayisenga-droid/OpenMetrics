# Production on the Coolify server (interim)

Until the project is close to done, production runs on the same server as staging, deployed by **Coolify** from [`deploy/docker-compose.coolify-production.yml`](../deploy/docker-compose.coolify-production.yml). It will later move to its own VM with plain Docker Compose and zero-downtime deploys, as [docs/production.md](production.md) and [ADR 011](adr/011-docker-compose-zero-downtime.md) describe.

| URL | Service | Notes |
| --- | --- | --- |
| https://open-metrics.com | `web` | The dashboard; sign-in through Zitadel |
| https://api.open-metrics.com | `backend` | Tracking endpoint `/t/v1/events`, `/api/v1/…` (the actuator is on port 9090, Docker network only) |
| https://auth.open-metrics.com | `zitadel-proxy` | Hosted login at `/ui/v2/login`, admin console at `/ui/console` |

In Coolify: project *OpenMetrics* → environment *production* → application *openmetrics-production*, on the server `localhost`, next to *openmetrics-staging*.

**DNS** (Cloudflare, *DNS only*, not proxied): an A record for `open-metrics.com` and the wildcard `*.open-metrics.com` both point to the server. `www.open-metrics.com` serves the same web app; signing in from there ends on `open-metrics.com`, where the sign-in callback goes. A redirect from `www` to the main domain (Coolify, *Domains*) is still to be set.

Running since 24 December 2026. At rest it uses about 1.3 GB of memory next to staging, leaving about 2.2 GB free.

## How it differs from the target setup

| | Here | Target VM (docs/production.md) |
| --- | --- | --- |
| Server | Shared with staging and Coolify (4 vCPUs, about 6 GB) | Its own VM |
| Proxy and TLS | Coolify's Traefik, routing by domain | Caddy with a fixed address, no client IPs in its logs |
| Tracking endpoint | `https://api.open-metrics.com/t/v1/events` | `https://open-metrics.com/t/v1/events` |
| Deploys | Coolify restarts the containers: for a short time tracking requests fail, and the tracker retries them | Blue/green, no failed requests (`deploy/deploy.sh`) |
| Images | Built on the server from the commit Coolify checks out | The images CI pushed to GHCR |
| Backups | None yet | Nightly, encrypted, to a bucket (docs/backups.md) |
| Email | Brevo (SMTP) | A mail provider |
| Actuator | `health` only, because the backend's domain is public | `health`, `metrics`, `errortracking` on the Docker network |

The same rules as staging apply to the proxy: no container publishes a port, and the backend trusts `X-Forwarded-For` from private addresses only, where Traefik connects from. Coolify's Traefik writes no access log by default; keep it that way, so client addresses are not logged.

## Secrets

Coolify generates every secret on the first deployment and keeps it. Nobody types or shares them; they are under the application's *Environment Variables* in Coolify.

| Variable | What it is |
| --- | --- |
| `SERVICE_PASSWORD_POSTGRES` | PostgreSQL `openmetrics` user; also Zitadel's database admin login |
| `SERVICE_PASSWORD_CLICKHOUSE` | ClickHouse `openmetrics` user |
| `SERVICE_PASSWORD_ZITADELDB` | Zitadel's own database user |
| `SERVICE_PASSWORD_ZITADELMASTERKEY` | 32 characters; encrypts Zitadel's secrets |
| `SERVICE_PASSWORDWITHSYMBOLS_ZITADELADMIN` | The first Zitadel admin, login name `admin@openmetrics.auth.open-metrics.com`. With symbols, because Zitadel's default password policy requires one |
| `SERVICE_PASSWORD_ZITADELCOOKIE` | Session cookie secret of the Zitadel login UI |
| `SERVICE_USER_MAILPIT`, `SERVICE_PASSWORD_MAILPIT` | Basic auth of Mailpit's UI, which has no domain in production |

**Never regenerate or change the database passwords or the master key** on a running production: the data was created with them.

Optional settings, empty by default: `ERROR_TRACKING_DSN` (docs/operations.md), `TRACKER_CDN_URL` (docs/production.md, "Tracker CDN"), `INGEST_RATE_LIMIT_PER_CLIENT`, `INGEST_RATE_LIMIT_PER_KEY`, `ZITADEL_ADMIN_EMAIL` (default `admin@open-metrics.com`, only read on the first deployment), `STRIPE_SECRET_KEY`, `STRIPE_WEBHOOK_SECRET`, `STRIPE_PRICES`, `EARLY_ACCESS_ENDS_ON` and `EARLY_ACCESS_COUPON` (docs/production.md, "Billing"), and `WEB_DOMAIN`, `API_DOMAIN`, `AUTH_DOMAIN`, if the domains change.

## Deploying

**Production does not deploy on a push.** Its *Auto Deploy* setting is off, so the repository webhook that deploys staging on every push to `main` leaves production alone. To release, deploy the current `main` by hand once staging has been checked:

- In Coolify: *openmetrics-production* → **Deploy**.
- With the API: `POST /api/v1/deploy?uuid=<application uuid>` with a Coolify API token.

The first deployment takes several minutes, because Zitadel initialises its instance. Every deployment builds the backend and web images on the server, while staging keeps running. Memory limits on each container keep production at about 4.4 GB at most, and in practice well below that. A build that runs while the server is under load can still run out of memory: watch the deployment log, and add swap on the server if it happens.

## Email

Zitadel sends verification codes and password resets through **Brevo** (EU, free plan: 300 emails a day), as `Open Metrics <noreply@open-metrics.com>`. The backend sends its transactional email (exports, deletions, scheduled reports) through the same provider and sender: its entrypoint turns `SMTP_HOST` (`host:port`), `SMTP_USER` and `SMTP_PASSWORD` into `SPRING_MAIL_*`, with STARTTLS required. Until `SMTP_HOST` and `SMTP_PASSWORD` are set, its emails go to Mailpit too. The free plan's daily limit counts both.

- **Domain:** `open-metrics.com` is authenticated in Brevo with four DNS records in Cloudflare (*DNS only*): the TXT `brevo-code:…` on the root, the CNAMEs `brevo1._domainkey` and `brevo2._domainkey` (DKIM), and the TXT `_dmarc` (`p=none`, reports to Brevo).
- **Settings in Coolify:** `SMTP_HOST` (`smtp-relay.brevo.com:587`), `SMTP_USER` (the login on Brevo's *SMTP & API* page) and `SMTP_PASSWORD` (an SMTP key generated on the same page). On each deployment `zitadel-setup` adds the provider, sets its password and activates it ([`deploy/zitadel/setup.mjs`](../deploy/zitadel/setup.mjs)). Without `SMTP_PASSWORD` the emails stay in Mailpit.
- **Rotating the key:** generate a new SMTP key in Brevo, replace `SMTP_PASSWORD` in Coolify, redeploy, then delete the old key in Brevo.
- **Changing host, user or sender:** Zitadel keeps those on an existing provider. Delete the provider *Open Metrics (setup.mjs)* in the Zitadel console (*Default settings* → *Email providers*), change the settings in Coolify and redeploy.
- **Activation can take a minute:** Zitadel applies the change to the provider in the background, so the first emails after a deployment may still go to Mailpit.
- **Bounces and complaints:** set `MAIL_WEBHOOK_TOKEN` in Coolify and create Brevo's webhook for `https://api.open-metrics.com/api/v1/public/email/events` ([production.md](production.md), "Bounces and complaints"). Without the token, bounced addresses keep getting email.
- **Tracking:** Brevo has no switch to turn off open and click tracking for SMTP emails. Keep "Anonymous email tracking" set to Yes in Brevo (Transactional → Settings → Tracking), so opens and clicks aren't linked to the address. The privacy page says so.

Mailpit still runs as Zitadel's first, inactive provider, but has no domain since 24 December 2026, when Brevo was confirmed working. Staging keeps its own Mailpit. To read production's Mailpit again, for example after deactivating Brevo, add a domain to the `mailpit` service in Coolify (port 8025) and redeploy.

## Checking it

```sh
curl -s -o /dev/null -w '%{http_code}\n' https://api.open-metrics.com/api/v1/sites # 401: the backend answers
curl -fsSI https://open-metrics.com/login | head -1                           # HTTP/2 200
curl -fsS https://auth.open-metrics.com/.well-known/openid-configuration | head -c 100
```

Logs: in Coolify, *openmetrics-production* → *Logs*, or `docker logs` on the server for the containers whose names start with the service name.
