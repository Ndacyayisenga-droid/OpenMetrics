# Staging environment

Staging runs the whole stack at public HTTPS URLs, so sign-up, sign-in and the API can be tested the way users will reach them. It is deployed by **Coolify** from [`deploy/docker-compose.staging.yml`](../deploy/docker-compose.staging.yml). Production is not affected by anything here: it stays on plain Docker Compose ([ADR 011](adr/011-docker-compose-zero-downtime.md)).

| URL | Service | Notes |
| --- | --- | --- |
| https://staging.open-metrics.com | `web` | Reads the data from the backend. Dashboard and Billing & Usage show no data until the stats and usage APIs exist (#59, #66) |
| https://api.staging.open-metrics.com | `backend` | `/actuator/health`, `/api/v1/…` (needs an access token from the staging Zitadel) |
| https://auth.staging.open-metrics.com | `zitadel-proxy` | Hosted login at `/ui/v2/login`, admin console at `/ui/console` |
| https://www.staging.open-metrics.com | `website` | The marketing website ([website.md](website.md)); the domain still has to be set up in DNS and Coolify (issues.md) |
| https://mail.staging.open-metrics.com | `mailpit` | Catches every email (verification codes, password reset) while no `SMTP_*` provider is set; browser basic auth |
| https://docs.open-metrics.com | `docs` | The public documentation site ([docs-site.md](docs-site.md)) |

## What runs where

| Service | Where | Image |
| --- | --- | --- |
| `web` | Staging server | Built from [`apps/web/Dockerfile`](../apps/web/Dockerfile) (Next.js standalone output) |
| `backend` | Staging server | Built from [`services/backend/Dockerfile`](../services/backend/Dockerfile) |
| PostgreSQL, ClickHouse, Zitadel (API, login UI, Caddy proxy), Mailpit | Staging server | The versions of the local stack ([`deploy/docker-compose.yml`](../deploy/docker-compose.yml)) |
| `zitadel-setup` | Staging server, exits when done | Runs [`deploy/zitadel/setup.mjs`](../deploy/zitadel/setup.mjs) on every deployment (idempotent) |
| `docs` | Staging server | Built on the server from [`docs-site/Dockerfile`](../docs-site/Dockerfile) (Zensical, served by Caddy) |

**ClickHouse needs SSE4.2.** The staging server is a KVM virtual machine; its CPU type is set on the hosting provider's side. Until December 2026 it was "QEMU Virtual CPU version 2.5+", which hides SSE4.2, so ClickHouse crashed with `Illegal instruction` and staging used ClickHouse Cloud. The provider changed it to "AMD EPYC-Genoa". If the server is ever moved or rebuilt, check the CPU before deploying (see [Logs and troubleshooting](#logs-and-troubleshooting)).

Coolify's Traefik proxy terminates TLS (Let's Encrypt) and routes each domain to its service. No container publishes a port: each public service names its port with `expose`, because Coolify routes to the first exposed port.

Traefik connects to the backend from the application's Docker network, so the backend trusts `X-Forwarded-For` from private addresses (`TRUSTED_PROXIES`) and takes the visitor's address from it for the tracking rate limits. Nothing in front of Traefik (no CDN) rewrites the address; if one is added, add its ranges too.

**Memory.** Staging shares a server of about 6 GB with Coolify (production was stopped on 2026-12-25 to make room; issues.md entry 82). Every service has production's memory limit (`mem_limit`), about 4.4 GB together, and the backend's heap is 60 % of its 1 GB: without limits the backend sized its heap from the whole server, and the kernel killed it seven times on 2026-12-25 for lack of memory.

## How the services find each other

1. `zitadel-api` initializes Zitadel on its first start and writes two tokens to the `zitadel-bootstrap` volume: one for the login UI and one for the setup user.
2. `zitadel-setup` waits until `zitadel-proxy` is healthy, configures Zitadel at its public URL (project, OIDC client `web`, login policy, branding, texts; see [identity.md](identity.md#what-is-configured)) and writes the web app's settings to `zitadel-bootstrap/web.env`.
3. `backend` reads the Zitadel project ID from `web.env` as its token audience, migrates PostgreSQL and ClickHouse with Flyway, and starts.
4. `web` loads `web.env` (client ID and secret, issuer, `AUTH_SECRET`) and starts.

## Configuration

Coolify stores the settings as environment variables of the application. The secrets have no defaults in the Compose file, and none of them are in Git.

| Variable | What it is |
| --- | --- |
| `POSTGRES_PASSWORD` | PostgreSQL `openmetrics` user; also Zitadel's database admin login |
| `ZITADEL_DB_PASSWORD` | Zitadel's own database user |
| `ZITADEL_MASTERKEY` | Exactly 32 characters; encrypts Zitadel's secrets. **Never change it on a running staging** |
| `ZITADEL_ADMIN_PASSWORD`, `ZITADEL_ADMIN_EMAIL` | The first-instance admin (login name `admin@openmetrics.auth.staging.open-metrics.com`) |
| `ZITADEL_LOGIN_COOKIE_SECRET` | Session cookie secret of the Zitadel login UI |
| `MAILPIT_UI_AUTH` | `user:password` for the Mailpit web UI |
| `SMTP_HOST`, `SMTP_USER`, `SMTP_PASSWORD` | Optional; a real mail provider for Zitadel's emails, as in production (Brevo: `smtp-relay.brevo.com:587`, the login and an SMTP key from Brevo's *SMTP & API* page; [production-coolify.md](production-coolify.md), "Email"). `zitadel-setup` adds and activates it on the next deployment once `SMTP_HOST` and `SMTP_PASSWORD` are set, and the backend sends its transactional email through it too; without them every email stays in Mailpit |
| `SERVICE_PASSWORD_CLICKHOUSE` | ClickHouse `openmetrics` user. Coolify generates it on the first deployment and keeps it; nobody sets it |
| `API_MOCKING` | Empty or unset (the default): the pages use the backend. `enabled`: the pages show the contract fixtures |
| `WEB_DOMAIN`, `AUTH_DOMAIN`, `API_DOMAIN` | Optional; default to `staging.open-metrics.com`, `auth.staging.open-metrics.com` and `api.staging.open-metrics.com`. The tracking snippet in the app sends events to `https://$API_DOMAIN` |
| `TRUSTED_PROXIES` | Optional; the address ranges whose `X-Forwarded-For` the backend trusts. Defaults to the private ranges (`10.0.0.0/8,172.16.0.0/12,192.168.0.0/16,fc00::/7`), where Traefik connects from |

The maintainer keeps a copy of all staging credentials outside Git. Ask them for access instead of sharing values in issues or chat.

## Deploying

**Every push to `main` deploys staging, from images built in CI.** The server never builds `web` or `backend`: a build there took up to 30 minutes and 1–2 GB of the server's memory (issues.md entry 82). Instead:

1. CI builds, tests and scans both images for the commit and pushes them to GHCR, tagged with its SHA ([deploy/README.md](../deploy/README.md), "Images").
2. The CI job *Staging (promote images, deploy)* moves the images' `staging` tag to that commit, unless a newer commit is already on `main`, whose own run deploys it.
3. The same job asks Coolify to deploy (`POST /api/v1/deploy?uuid=<application uuid>`, with the repository secret `COOLIFY_TOKEN`: a Coolify API token with the *deploy* permission). Coolify pulls the `staging` images (`pull_policy: always`) and restarts what changed. Without the secret the images are still promoted, and **Redeploy** in Coolify deploys them.

Coolify's own auto-deploy is off, so a push no longer deploys before its images exist. To run another commit, for example to roll back, set `IMAGE_TAG` to its full SHA in Coolify and redeploy; remove it to follow `staging` again. Only `zitadel-setup`, a copy of one script, and `docs`, a small static site, are still built on the server.

To deploy by hand, for example after changing an environment variable:

- **From the Coolify dashboard:** project *OpenMetrics* → environment *staging* → application *openmetrics-staging* → **Deploy**.
- **From the API:** `POST /api/v1/deploy?uuid=<application uuid>` with a Coolify API token (a GET is refused with 405).

If pushes stop deploying, look at the *Staging* job of the push's CI run: a notice means `COOLIFY_TOKEN` is missing, an HTTP error that the token is wrong or lacks the deploy permission.

A deployment pulls the images, then starts the services in dependency order. The application settings in Coolify are:

| Setting | Value |
| --- | --- |
| Build pack | Docker Compose |
| Repository and branch | this repository, `main` (read-only deploy key) |
| Auto-deploy | Off: CI deploys once the images are pushed (above) |
| Base directory | `/`; Compose paths are relative to the repository root, where Coolify runs Compose |
| Compose file | `/deploy/docker-compose.staging.yml` |
| Domains | `web` → `https://staging.open-metrics.com`, `backend` → `https://api.staging.open-metrics.com`, `zitadel-proxy` → `https://auth.staging.open-metrics.com`, `mailpit` → `https://mail.staging.open-metrics.com`, `docs` → `https://docs.open-metrics.com`, `website` → `https://www.staging.open-metrics.com` |

To check the Compose file locally (it warns about the unset secrets; Coolify's own key `exclude_from_hc` fails the local schema check and can be ignored):

```bash
docker compose --project-directory . -f deploy/docker-compose.staging.yml config
```

## Trying it

1. Open https://staging.open-metrics.com and choose **Sign in**, then **Register new user**.
2. Enter a name and any email address (nothing is sent outside), choose **Password**, and set one.
3. Open https://mail.staging.open-metrics.com, find the "Verify email" message and enter its code.
4. You land on the dashboard. The account menu shows your name and email; **Sign out** returns to the sign-in page.

To call the API, get an access token from the staging Zitadel (for example with the OIDC client `web`) and send it as `Authorization: Bearer <token>` to `https://api.staging.open-metrics.com/api/v1/me`. Without a valid token the answer is `401` with problem details.

## Logs and troubleshooting

- **Logs:** in Coolify open the application, then **Logs** and pick the service. The deployment log shows the build and the start order.
- **A service stays unhealthy:** the deployment log names it ("dependency failed to start"). Check that service's logs first.
- **The login page shows texts naming Zitadel:** restart `zitadel-login` once after `zitadel-setup` changed the texts. The password step of the sign-up still says "Create your Zitadel account" even then: the hosted login does not apply the custom text on that step.
- **A domain has no valid certificate:** Traefik requests it on the first request after the service is healthy; a service that never starts never gets one.
- **Check the server's CPU:** `grep -c sse4_2 /proc/cpuinfo` prints `0` when ClickHouse cannot run there.
- **Pages load slowly:** the web service's log names every backend call that took a second or more (`Backend GET /api/... → 200 took 1234 ms`). Then check the backend's and ClickHouse's logs for those requests.

## Moving from ClickHouse Cloud to the server

Staging used ClickHouse Cloud until the server's CPU reported `sse4_2`. To switch an existing staging over:

1. Deploy. Coolify generates the new ClickHouse password, and the backend's Flyway creates the tables, empty.
2. Copy `events` and `events_daily` from ClickHouse Cloud with `INSERT INTO … SELECT * FROM remoteSecure('<host>:9440', 'openmetrics', '<table>', …)`, run once per table in the new `clickhouse` container. `events_daily` is copied too: PostgreSQL's `rollup_progress` still lists those days as built, and the rollup job only rebuilds the last 7. The other tables stay empty.
3. Delete `CLICKHOUSE_URL`, `CLICKHOUSE_USERNAME` and `CLICKHOUSE_PASSWORD` in Coolify, then the ClickHouse Cloud service, so the trial does not turn into a bill.
