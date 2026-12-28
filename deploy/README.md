# deploy

Deployment configuration:

- `docker-compose.yml`: the local development stack (below)
- `docker-compose.staging.yml`: the staging deployment on Coolify ([docs/staging.md](../docs/staging.md))
- `docker-compose.coolify-production.yml`: production for now, on the same Coolify server ([docs/production-coolify.md](../docs/production-coolify.md))
- `docker-compose.prod.yml`, `docker-compose.prod-app.yml`, `caddy/` and `prod.env.example`: the production deployment on one VM behind Caddy ([docs/production.md](../docs/production.md))
- `backup/`, `clickhouse/backups.xml`, `postgres/pg_hba.conf` and `test-backup.sh`: nightly encrypted backups of production's databases, PostgreSQL's WAL every minute for point-in-time recovery, the restore, and their test ([docs/backups.md](../docs/backups.md))
- `deploy.sh`: deploys a version to production without downtime; `test-deploy.sh` and `send-events.mjs` test it under load ([docs/production.md, "Deploying"](../docs/production.md#deploying))

See [docs/ARCHITECTURE.md](../docs/ARCHITECTURE.md), sections 5.2, 5.6 and 17.

## Images

CI builds the `web` and `backend` images once per commit to `main` and pushes them to the GitHub Container Registry, tagged with the full commit SHA. Every environment runs those same images; nothing is rebuilt for an environment.

| Image | Built from | Checked in CI before the push |
| --- | --- | --- |
| `ghcr.io/ndacyayisenga-droid/openmetrics-web:<sha>` | [`apps/web/Dockerfile`](../apps/web/Dockerfile) | [`apps/web/scripts/smoke-test-image.sh`](../apps/web/scripts/smoke-test-image.sh): sign-in page, tracker script, sign-in redirect and the `HEALTHCHECK` |
| `ghcr.io/ndacyayisenga-droid/openmetrics-backend:<sha>` | [`services/backend/Dockerfile`](../services/backend/Dockerfile) | [`services/backend/scripts/smoke-test.sh`](../services/backend/scripts/smoke-test.sh): `UP` with the migrations of both databases applied |

- **One image for every environment:** the web app reads `BACKEND_URL`, the sign-in settings and the tracking settings at runtime, not at build time, so the environment is set where the image runs.
- **Scanning:** both images are scanned with [Trivy](https://trivy.dev) on every pull request that changes them and on `main`. A critical vulnerability with a fixed version fails the job, and nothing is pushed. Critical vulnerabilities without a fix are left out (`ignore-unfixed`): there is nothing to update to, and blocking every merge would not remove them. Run `trivy image <image>` to see them.
- **Base images** are updated by Dependabot (`.github/dependabot.yml`).
- **Access:** the packages belong to the repository owner. `openmetrics-web` and `openmetrics-backend` are public, so servers pull them without a token.
- **`staging` tag:** after both images of a `main` commit are pushed, CI moves their `staging` tag to that commit and deploys staging ([docs/staging.md](../docs/staging.md), "Deploying").

Pull a commit's images with, for example:

```bash
docker pull ghcr.io/ndacyayisenga-droid/openmetrics-web:<commit-sha>
docker pull ghcr.io/ndacyayisenga-droid/openmetrics-backend:<commit-sha>
```

## Local development stack

PostgreSQL, ClickHouse, the identity provider (Zitadel, section 5.6) and a mail catcher (Mailpit), started with one command from the repository root:

```bash
docker compose -f deploy/docker-compose.yml up -d --wait   # start, and wait until every service is healthy
docker compose -f deploy/docker-compose.yml ps             # status
docker compose -f deploy/docker-compose.yml logs -f zitadel-api
docker compose -f deploy/docker-compose.yml down           # stop; data is kept in named volumes
docker compose -f deploy/docker-compose.yml down -v        # stop and delete all data
```

The first start takes a few minutes for the image downloads; Zitadel then initialises its instance (about 20 seconds). Requires Docker with Compose v2.

### Services, ports and credentials

All ports are bound to `127.0.0.1`. The credentials are local-development defaults, **not secrets**: never use them, or this file, for a deployment.

| Service | Image | Address | Credentials |
| --- | --- | --- | --- |
| PostgreSQL (application database) | `postgres:18.7-alpine` | `localhost:5432`, database `openmetrics` | `openmetrics` / `openmetrics` |
| ClickHouse | `clickhouse/clickhouse-server:26.8.64.6` (LTS) | HTTP `localhost:8123`, native `localhost:9000`, database `openmetrics` | `openmetrics` / `openmetrics` |
| Zitadel console | `ghcr.io/zitadel/zitadel:v4.22.0` | http://localhost:8081/ui/console | `admin@openmetrics.localhost` / `Password1!` |
| Zitadel login UI | `ghcr.io/zitadel/zitadel-login:v4.22.0` | http://localhost:8081/ui/v2/login | (users of the instance) |
| Zitadel OIDC issuer | | `http://localhost:8081` (discovery: `/.well-known/openid-configuration`) | |
| Mailpit UI | `axllent/mailpit:v1.35.1` | http://localhost:8025 | none |
| Mailpit SMTP | | `localhost:1025` (any credentials, no TLS) | |

Connection strings:

```text
PostgreSQL  jdbc:postgresql://localhost:5432/openmetrics   (user openmetrics, password openmetrics)
ClickHouse  jdbc:clickhouse://localhost:8123/openmetrics   (user openmetrics, password openmetrics)
```

### How it fits together

- **PostgreSQL** holds the application database `openmetrics` and Zitadel's own database `zitadel` (role `zitadel`), created by [`postgres/initdb/10-zitadel.sh`](postgres/initdb/10-zitadel.sh) on the first start. Changing the PostgreSQL or Zitadel database variables later has no effect until the volume is recreated (`down -v`).
- **Zitadel v4** runs as two containers, the API (`zitadel-api`) and the login UI (`zitadel-login`), served from one origin by a small Caddy proxy (`zitadel-proxy`, [`zitadel/Caddyfile`](zitadel/Caddyfile)). On the first start, `zitadel-api` creates the instance with the organization `OpenMetrics` and the administrator above, and writes two access tokens to the `zitadel-bootstrap` volume: the login UI's, and that of the machine user `openmetrics-setup`, which `pnpm identity:setup` ([`zitadel/setup.mjs`](zitadel/setup.mjs)) uses to create the OpenMetrics project, the `web` OIDC application, the login policy and the branding. The login UI requires email verification (`EMAIL_VERIFICATION`). See [docs/identity.md](../docs/identity.md).
- **Emails** that Zitadel sends (verification, password reset) go to Mailpit; open the Mailpit UI to read them. Mailpit keeps them across restarts.
- Health checks: every service has one, so `up --wait` returns only when the whole stack is usable. Images are pinned to exact versions.

### Changing settings

Every variable has a default in `docker-compose.yml`. To change one, copy [`.env.example`](.env.example) to `deploy/.env` (not committed) and edit it; Compose reads it automatically. For example, set `POSTGRES_PORT=5433` if port 5432 is taken.

`ZITADEL_MASTERKEY` encrypts Zitadel's data: changing it after the first start makes the instance unreadable, so recreate the volumes (`down -v`) when you change it.

### Troubleshooting

- **A port is already in use**: change it in `deploy/.env`.
- **Zitadel does not become healthy**: `docker compose -f deploy/docker-compose.yml logs zitadel-api`. After changing Zitadel variables, start from scratch with `down -v`.
- **Login redirects to the wrong port**: `ZITADEL_PORT` is part of Zitadel's external URL; after changing it, recreate the volumes.
