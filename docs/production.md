# Production

The product runs on one EU virtual machine with Docker Compose ([ADR 011](adr/011-docker-compose-zero-downtime.md); [ARCHITECTURE.md](ARCHITECTURE.md) sections 5.2 and 15.2). This page sets up that machine and starts the stack. Deploying a new version without downtime is [#75](https://github.com/Ndacyayisenga-droid/OpenMetrics/issues/75), and backups are [#77](https://github.com/Ndacyayisenga-droid/OpenMetrics/issues/77).

## What runs

[`deploy/docker-compose.prod.yml`](../deploy/docker-compose.prod.yml), with its settings in an environment file on the server ([`deploy/prod.env.example`](../deploy/prod.env.example) lists them):

| Service | Image | Reachable from | Memory limit |
| --- | --- | --- | --- |
| `caddy` | `caddy:2.11.9-alpine` with [`deploy/caddy/Caddyfile`](../deploy/caddy/Caddyfile) | The internet: ports 80 and 443 (TCP, and UDP for HTTP/3) | 256 MB |
| `web` | `ghcr.io/ndacyayisenga-droid/openmetrics-web:<IMAGE_TAG>` | Caddy | 768 MB |
| `backend` | `ghcr.io/ndacyayisenga-droid/openmetrics-backend:<IMAGE_TAG>` | Caddy (`/t/*` only) and `web` | 1.5 GB |
| `postgres` | `postgres:18.7-alpine` | `backend` only | 1 GB |
| `clickhouse` | `clickhouse/clickhouse-server:26.11.19.9` | `backend` only | 3 GB |

- **Routing:** Caddy sends the tracking endpoint (`/t/*`) to the backend and everything else to the web app. The tracker script (`/om.js`) and the tracking endpoint share the public origin. The backend's API and `/actuator` are reachable only on the Docker network.
- **Isolation:** the databases are on an internal Docker network, which only the backend shares; it has no internet access and no published port.
- **Identity:** the managed identity provider. No identity provider runs on the VM.
- **Health:** every service has a health check. The backend reports healthy once it is ready (databases reachable, migrations applied), and Caddy starts only after the web app and the backend are healthy.
- **Logs:** each container's log is capped at five files of 10 MB.

## Privacy at the proxy

- **TLS:** Caddy gets and renews a Let's Encrypt certificate for `DOMAIN` and redirects HTTP to HTTPS. Every response carries `Strict-Transport-Security: max-age=31536000; includeSubDomains`; the `Server` header is removed.
- **No client addresses in logs:** the access log keeps method, host, path, status, size and duration. It drops the client address and port, every request header (so also cookies and `Authorization`) and the response headers. The same filter applies to Caddy's own logs, whose reverse-proxy errors carry the request.
- **The client address for the backend:** Caddy trusts no proxy in front of it. It ignores an `X-Forwarded-For` sent by the client and sets its own from the connection. The backend trusts `X-Forwarded-For` only from Caddy's fixed address, `172.30.0.2` (`OPENMETRICS_INGEST_TRUSTED_PROXIES`), and keeps the address in memory only (section 15.2).

Checked locally with the production file (December 2026):
- requests with a forged `X-Forwarded-For`, and failed requests while the backend was stopped, left no address in Caddy's logs;
- a header-echoing stand-in for the backend received the connection address instead of the forged one.

## The virtual machine

The machine itself (provider account, server, firewall, SSH keys, DNS) is set up and documented in the private `infrastructure` repository. It needs:

| What | Value |
| --- | --- |
| Location | EU, for example Hetzner in Germany |
| Size | 4 vCPUs and 8 GB of memory (the memory limits above leave about 1 GB to the system); disk for 24 months of events |
| System | A current Ubuntu LTS with Docker Engine and the Compose plugin, from Docker's own packages |
| Firewall | Inbound 22/tcp (SSH, keys only), 80/tcp, 443/tcp and 443/udp; nothing else |
| DNS | An `A` record from `DOMAIN` to the VM. Add an `AAAA` record only when Docker on the VM has IPv6 enabled: otherwise Docker forwards IPv6 connections through a proxy, every IPv6 visitor arrives with the same address, and they share one rate limit |

## Identity provider

Production signs in with the managed Zitadel instance (issues.md, entry 9). `deploy/zitadel/setup.mjs` sets it up as it does the local one:
- the project, whose ID is the backend's audience;
- the web app's OIDC client, with the redirect URI `https://<DOMAIN>/api/auth/callback/zitadel`;
- the login policy and the branding.

It writes the five `AUTH_*` settings into the environment file and keeps its other lines. Run it from a checkout of the repository with a token of an instance owner, then copy the file to the server:

```bash
ZITADEL_URL=https://<instance>.zitadel.cloud WEB_URL=https://<DOMAIN> \
  ZITADEL_SETUP_TOKEN=<instance-owner token> ENV_FILE=prod.env node deploy/zitadel/setup.mjs
```

Run it again after changing `DOMAIN`. It keeps the client secret unless `ROTATE_SECRET=1` is set.

## Secrets

No secret is in Git. The settings live in `/etc/openmetrics/prod.env` on the server, owned by root with mode 600, and are also kept in the team's password manager. `docker compose` refuses to start when a required setting is missing.

| Setting | Where it comes from |
| --- | --- |
| `IMAGE_TAG` | The full SHA of the commit to run; its images are in GHCR once CI has passed on `main` (deploy/README.md, "Images") |
| `DOMAIN`, `ACME_EMAIL` | The public host name and the contact address for Let's Encrypt |
| `POSTGRES_PASSWORD`, `CLICKHOUSE_PASSWORD` | `openssl rand -base64 32` each, before the first start: the databases create their user with them |
| `AUTH_ZITADEL_*`, `AUTH_SECRET` | `deploy/zitadel/setup.mjs` (above) |

The server pulls the images from GHCR. While the packages are private, log in once with a token that has only `read:packages`: `docker login ghcr.io -u <user>` on the server, with the token as the password.

## First start

On the server, with the repository's `deploy` directory copied to `/opt/openmetrics` and the environment file in place:

```bash
cd /opt/openmetrics
docker compose -f docker-compose.prod.yml --env-file /etc/openmetrics/prod.env up -d --wait
```

The backend applies the database migrations when it starts. Then check:

```bash
curl -sI https://<DOMAIN>/login | grep -i strict-transport      # HTTPS with HSTS
curl -s -o /dev/null -w '%{http_code}\n' http://<DOMAIN>/      # 308: redirect to HTTPS
curl -s -X POST https://<DOMAIN>/t/v1/events -d '{}'           # the backend's problem details: missing_key
docker compose -f docker-compose.prod.yml --env-file /etc/openmetrics/prod.env logs caddy | grep -c remote_ip   # 0
```

Then sign up through the web app, create a site and send it a pageview. It should show on the dashboard.

## Running another version

Until the zero-downtime deploy (#75) exists, set `IMAGE_TAG` to the new commit's SHA and run the same `up -d --wait`. The web app and the backend are restarted, and tracking requests fail for the few seconds this takes. The migrations follow expand → migrate → contract (ADR 004), so the previous version can be started again the same way.
