# Production

The product runs on one EU virtual machine with Docker Compose ([ADR 011](adr/011-docker-compose-zero-downtime.md); [ARCHITECTURE.md](ARCHITECTURE.md) sections 5.2 and 15.2). This page sets up that machine, starts the stack and deploys new versions without downtime. Backups are [#77](https://github.com/Ndacyayisenga-droid/OpenMetrics/issues/77).

> **For now production runs on the Coolify server next to staging**, at https://open-metrics.com: see [production-coolify.md](production-coolify.md). This page describes the target setup it will move to.

## What runs

Two Compose files, with their settings in an environment file on the server ([`deploy/prod.env.example`](../deploy/prod.env.example) lists them):
- [`deploy/docker-compose.prod.yml`](../deploy/docker-compose.prod.yml) holds what stays while versions change: Caddy and the databases;
- [`deploy/docker-compose.prod-app.yml`](../deploy/docker-compose.prod-app.yml) holds the web app and the backend of one version, in one of two colors, blue or green (see [Deploying](#deploying)).

| Service | Image | Reachable from | Memory limit |
| --- | --- | --- | --- |
| `caddy` | `caddy:2.11.9-alpine` with [`deploy/caddy/Caddyfile`](../deploy/caddy/Caddyfile) | The internet: ports 80 and 443 (TCP, and UDP for HTTP/3) | 256 MB |
| `web-<color>` | `ghcr.io/ndacyayisenga-droid/openmetrics-web:<commit SHA>` | Caddy | 768 MB |
| `backend-<color>` | `ghcr.io/ndacyayisenga-droid/openmetrics-backend:<commit SHA>` | Caddy (`/t/*` and the public Stats API only) and the web app of its color | 1.5 GB |
| `postgres` | `postgres:18.7-alpine` | The backends only | 1 GB |
| `clickhouse` | `clickhouse/clickhouse-server:26.12.3.7` | The backends only | 3 GB |

- **Routing:** Caddy sends the tracking endpoint (`/t/*`) and the public Stats API's requests (`GET /api/v1/sites/<id>/stats/...` with `Authorization: Bearer om_sk_...`) to the backend, and everything else to the web app. The tracker script (`/s/om.<hash>.js`, see "Tracker CDN") and the tracking endpoint share the public origin. The rest of the backend's API and `/actuator` are reachable only on the Docker network.
- **Isolation:** the databases are on an internal Docker network, which only the backends share; it has no internet access and no published port.
- **Identity:** the managed identity provider. No identity provider runs on the VM.
- **Reference rates:** the backend's worker downloads the European Central Bank's euro reference rates for revenue reports every 6 hours (job `fx-rates`, `https://www.ecb.europa.eu/stats/eurofxref/`), so it needs outbound HTTPS to that host. A failed download is logged as an error; reports then use the last rates loaded, for up to 7 days.
- **Health:** every service has a health check. The backend reports healthy once it is ready (databases reachable, migrations applied); Caddy sends traffic to a color only after its web app and backend are healthy.
- **Logs:** each container's log is capped at five files of 10 MB; the backend logs JSON.
- **Monitoring:** error tracking, uptime checks, metrics and alerts ([operations.md](operations.md)).
- **Backups:** the `backup` service backs up both databases every night, encrypted, to object storage in another location, and restores them ([backups.md](backups.md)). It is the only service besides Caddy, the web app and the backend with internet access, on its own network.

## Privacy at the proxy

- **TLS:** Caddy gets and renews a Let's Encrypt certificate for `DOMAIN` and redirects HTTP to HTTPS. Every response carries `Strict-Transport-Security: max-age=31536000; includeSubDomains`; the `Server` header is removed.
- **No client addresses in logs:** the access log keeps method, host, path, status, size and duration. It drops the client address and port, every request header (so also cookies and `Authorization`) and the response headers. The same filter applies to Caddy's own logs, whose reverse-proxy errors carry the request.
- **The client address for the backend:** Caddy trusts no proxy in front of it. It ignores an `X-Forwarded-For` sent by the client and sets its own from the connection. The backend trusts `X-Forwarded-For` only from Caddy's fixed address, `172.30.0.2` (`OPENMETRICS_INGEST_TRUSTED_PROXIES`), and keeps the address in memory only (section 15.2).

Checked locally with the production file (December 2026):
- requests with a forged `X-Forwarded-For`, and failed requests while the backend was stopped, left no address in Caddy's logs;
- a header-echoing stand-in for the backend received the connection address instead of the forged one.

## Tracker CDN

Tracked websites load the tracker script from `/s/om.<hash>.js` (issue #76). Each file is a release from `packages/tracker/releases`. A release is named by its content, never changes and is never removed, because the snippets pin it with Subresource Integrity (`integrity` and `crossorigin="anonymous"`). The web app serves every release with `Cache-Control: public, max-age=31536000, immutable` and `Access-Control-Allow-Origin: *`. A browser needs the CORS header to check the integrity of a script from another origin. New snippets get the release named in `releases/latest.json`, and CI fails when the tracker built from the source is not that release (`pnpm --filter @openmetrics/tracker release:check`). After changing the tracker, or after an esbuild update changes its output, run `pnpm --filter @openmetrics/tracker release` and commit `packages/tracker/releases/`.

Releases are published to a CDN by pulling: a pull zone whose origin is `https://<DOMAIN>` fetches each release once and keeps it as long as the headers allow. Deploying an image that contains a new release is the publication, and nothing has to be uploaded. To put a CDN in front:

1. Create a pull zone at a CDN provider with servers in the EU, with origin `https://<DOMAIN>` and its own host name, for example `cdn.open-metrics.com` (a CNAME record to the provider).
2. Configure it to:
   - honour the origin's `Cache-Control`;
   - ignore query strings in the cache key;
   - pass `Access-Control-Allow-Origin` through;
   - cache only `/s/*`. Other paths, the dashboard included, must not be served through it.
3. Turn its request logging off, or, where the provider cannot turn it off, set it to anonymize client IP addresses (section 15.2). Record what the provider logs and for how long.
4. Add the provider to the list of sub-processors (section 15.2, P10), and mention it on the documentation site's privacy page (`docs-site/content/privacy.md`, "Where an IP address appears").
5. Set `TRACKER_CDN_URL=https://cdn.open-metrics.com` in `/etc/openmetrics/prod.env` and deploy. New snippets then load the script from the CDN and send events to `https://<DOMAIN>` (`data-api`). Snippets that are already installed keep working, because the web app still serves every release.

To check it:
- `curl -sI https://cdn.open-metrics.com/s/<file from latest.json>` answers `200` with the cache and CORS headers above;
- a second request shows a cache hit in the provider's header;
- `curl -sI https://cdn.open-metrics.com/login` must not return the sign-in page.

## The virtual machine

The machine itself (server, firewall, SSH keys, DNS and the buckets) is described with OpenTofu in [`infra/tofu`](../infra/tofu) and applied by the owner ([infrastructure.md](infrastructure.md)). It needs:

| What | Value |
| --- | --- |
| Location | EU, for example Hetzner in Germany |
| Size | 4 vCPUs and 8 GB of memory (the memory limits above leave about 1 GB to the system); disk for 24 months of events. During a deploy both colors run for about a minute: their limits then add up to more than the memory, but the new color is still starting and uses far less |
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

## Email

The backend sends transactional email (finished exports, deletions, scheduled reports) through an SMTP provider, for example Brevo (`smtp-relay.brevo.com`, port 587, an SMTP key as the password). Without `SMTP_HOST` it sends nothing and logs a warning for each email. The Coolify deployment uses the provider Zitadel uses ([production-coolify.md](production-coolify.md), "Email"). The links in scheduled report emails (the report, confirming, unsubscribing) point to `https://<DOMAIN>`: the Compose file sets `OPENMETRICS_REPORTS_APP_URL` from it.

The sender's domain must prove that the provider may send for it, or mailbox providers put the emails into spam or refuse them:

- **SPF:** a TXT record on the domain that includes the provider (Brevo: `v=spf1 include:spf.brevo.com ~all`). A domain has one SPF record: add the provider to the existing one.
- **DKIM:** the provider's signing keys, usually CNAME records such as `brevo1._domainkey` and `brevo2._domainkey`. The provider shows them when the domain is added.
- **DMARC:** a TXT record on `_dmarc.<domain>`. Start with `v=DMARC1; p=none; rua=mailto:<reports address>`, read the reports, then move to `p=quarantine`.
- **Sender:** `MAIL_FROM`, for example `Open Metrics <no-reply@<domain>>`, on the authenticated domain.

To check what is published, run `node tools/email-dns.mjs <domain>` (for another provider: `--selectors s1,s2 --spf-include <provider's SPF domain>`). It checks for one SPF record that includes the provider and ends in `~all` or `-all`, a DKIM CNAME or key for each selector, and one DMARC record with a policy; `p=none` passes with a warning. [`.github/workflows/email-dns.yml`](../.github/workflows/email-dns.yml) runs it every Monday for the domain in the repository variable `EMAIL_DOMAIN` (Settings → Secrets and variables → Actions → Variables; `EMAIL_DKIM_SELECTORS` and `EMAIL_SPF_INCLUDE` for another provider) and fails when a record is missing or wrong. Nothing runs while `EMAIL_DOMAIN` is unset.

To check that messages pass, set `OPENMETRICS_MAIL_TEST_TO=<your address>` for one start of the backend: it sends a test email with a plain-text and an HTML part. Check the received message's headers for `spf=pass`, `dkim=pass` and `dmarc=pass`, then remove the setting. A delivery that fails is retried for about an hour; the last failure fails the job and is reported to error tracking.

### Bounces and complaints

Sending again to an address that bounced or that marked an email as spam hurts the domain's reputation. The email provider reports these events to `POST https://<DOMAIN>/api/v1/public/email/events` (Caddy sends it to the backend; on Coolify `https://api.open-metrics.com/api/v1/public/email/events`). The backend then stops emailing the address: on `hard_bounce`, `invalid_email`, `blocked` and `spam`. A soft bounce (a full mailbox, a server that is down for a while) changes nothing; the provider retries those itself. The backend stores a SHA-256 hash of the lowercased address and the reason, never the address, and an email to a suppressed address is dropped: its job succeeds, and the log names the template and the job.

1. Create a random token: `openssl rand -hex 32`. Set it as `MAIL_WEBHOOK_TOKEN` (at least 16 characters). Without it the endpoint answers `404`, and nothing is suppressed.
2. In Brevo, create a transactional webhook for the events *Hard bounce*, *Invalid email*, *Blocked* and *Complaint (spam)* with the URL above and the header `X-Webhook-Token: <token>`. Brevo's web form has no field for headers, so create it through the API (an API key with access to webhooks):

   ```sh
   curl -sS https://api.brevo.com/v3/webhooks -H "api-key: $BREVO_API_KEY" -H 'Content-Type: application/json' \
     -d '{"type":"transactional","url":"https://<DOMAIN>/api/v1/public/email/events",
          "events":["hardBounce","invalid","blocked","spam"],
          "headers":[{"key":"X-Webhook-Token","value":"<token>"}],
          "description":"Open Metrics suppressions"}'
   ```

3. Check it: send a test email to a made-up address on a real domain, for example `no-such-person-<random>@gmail.com`. The backend log shows `Suppressed an address after a hard_bounce event`.

A request with a missing or wrong token answers `401`. Another provider works if it can send JSON with `event` and `email` fields and a custom header.

To email an address again (someone fixed their mailbox, or a complaint was a mistake), delete its row:

```sql
DELETE FROM email_suppressions
WHERE address_hash = encode(sha256(convert_to(lower(trim('<address>')), 'UTF8')), 'hex');
```

Brevo keeps its own list of blocked contacts: remove the address there as well.

## Object storage

Data exports are written to an S3-compatible bucket in the EU, for example Hetzner Object Storage, and downloaded through links that expire. Files to import are uploaded to the same bucket through links that expire, and deleted when the import ends. Without the `EXPORTS_S3_*` settings, exports and imports are off: creating one answers `409 conflict`.

1. Create a bucket for exports only, not the backup bucket, with private access.
2. Add a lifecycle rule that deletes objects 8 days after creation. The backend deletes each file 7 days after it is ready; the rule removes anything it missed.
3. Create an access key that can read, write, list and delete in this bucket only.
4. For uploads from the browser (imports), add a CORS rule that allows `PUT` from the app's origin (`https://<DOMAIN>`) with the `Content-Type` header.
5. Set `EXPORTS_S3_ENDPOINT` (for example `https://fsn1.your-objectstorage.com`), `EXPORTS_S3_REGION` (`fsn1`), `EXPORTS_S3_BUCKET`, `EXPORTS_S3_ACCESS_KEY_ID` and `EXPORTS_S3_SECRET_ACCESS_KEY`. The web app gets the endpoint as `OBJECT_STORAGE_URL`, and its Content Security Policy allows uploads there.

ClickHouse writes the files itself with its `s3` function, so it must reach the endpoint too; ClickHouse masks the key in its query log. The backend addresses the bucket path-style (`<endpoint>/<bucket>/<key>`). People download and upload straight from and to the endpoint, so it must be reachable from the internet.

## Billing

Subscriptions, invoices and VAT go through Stripe (docs/ARCHITECTURE.md section 11.3). Card and bank details are entered at Stripe only. Without the three `STRIPE_*` settings, billing is off: Billing & Usage shows the plan without buttons, and Stripe's webhook answers `503`.

1. In Stripe, create a product per paid plan with a monthly price. Note each price's id (`price_...`).
2. Turn on Stripe Tax, add the tax registrations, and set the products' tax code.
3. Configure the customer portal: customers may update the payment method and billing details, see invoices, switch between the plans' prices (with proration), and cancel at the end of the period.
4. Under *Subscriptions and emails*, choose what happens after all retries of a failed payment: cancel the subscription or mark it unpaid. Either returns the organization to the default plan.
5. Add a webhook endpoint `https://<DOMAIN>/api/v1/public/billing/stripe-events` (Caddy sends it to the backend; on Coolify `https://api.open-metrics.com/api/v1/public/billing/stripe-events`) with the events `checkout.session.completed`, `customer.subscription.created`, `customer.subscription.updated`, `customer.subscription.deleted`, `customer.subscription.paused`, `customer.subscription.resumed`, `invoice.paid` and `invoice.payment_failed`.
6. Set `STRIPE_SECRET_KEY` (a restricted key is enough if it can write customers, Checkout sessions and portal sessions and read subscriptions), `STRIPE_WEBHOOK_SECRET` (the endpoint's signing secret, `whsec_...`) and `STRIPE_PRICES`: `plan_id:price_id` pairs, comma-separated, in the order checkout offers them, for example `team:price_123,business:price_456`. Each plan id must exist in the `plans` table.

Use the test mode's keys on staging. The trial's length is `OPENMETRICS_BILLING_TRIAL_DAYS` (14).

The plans to sell and their prices are in [ADR 022](adr/022-plans-limits-and-prices.md): products **Starter** (€12), **Team** (€49) and **Business** (€149) a month, VAT excluded, so `STRIPE_PRICES=starter:price_…,team:price_…,business:price_…`. Free has no Stripe price. On the day the live prices work, start paid plans and give early-access organizations their 60 days' notice:

1. In Stripe, create the early-access coupon: 50 % off, for 3 months (ADR 022). Set `EARLY_ACCESS_COUPON` to its id; checkout applies it while an organization is on early access.
2. Start paid plans: Free becomes the default plan.

   ```sh
   psql "$DATABASE_URL" -1 -f db/runbooks/start-paid-plans.sql
   ```

3. Set `EARLY_ACCESS_ENDS_ON` to the day 60 days from now, for example `2027-03-01`, and redeploy. Within an hour (`OPENMETRICS_BILLING_NOTICE_INTERVAL`) the owners of every early-access organization get the notice (`billing-early-access-ending`) by email and in the app: the day, last month's events in production, the plan that fits them and, with the coupon, the discount. Each owner gets it once per day set; an organization that joins early access later is told at the next run. Changing the day sends a new notice.
4. On that day, move the organizations still on early access to Free, then remove `EARLY_ACCESS_ENDS_ON` and `EARLY_ACCESS_COUPON`:

   ```sh
   psql "$DATABASE_URL" -1 -f db/runbooks/end-early-access.sql
   ```

## Secrets

No secret is in Git. The settings live in `/etc/openmetrics/prod.env` on the server, owned by the deploy user (below) with mode 600, and are also kept in the team's password manager. `docker compose` refuses to start when a required setting is missing.

| Setting | Where it comes from |
| --- | --- |
| `DOMAIN`, `ACME_EMAIL` | The public host name and the contact address for Let's Encrypt |
| `POSTGRES_PASSWORD`, `CLICKHOUSE_PASSWORD` | `openssl rand -base64 32` each, before the first start: the databases create their user with them |
| `AUTH_ZITADEL_*`, `AUTH_SECRET` | `deploy/zitadel/setup.mjs` (above) |
| `BACKUP_S3_*`, `BACKUP_AGE_RECIPIENT` | The backup bucket's access key and the age public key ([backups.md](backups.md), "Setting it up"); the age private key is kept off the server |
| `ERROR_TRACKING_DSN` | Optional: the DSN of the error-tracking project ([operations.md](operations.md), "Error tracking") |
| `SMTP_HOST`, `SMTP_PORT`, `SMTP_USER`, `SMTP_PASSWORD`, `MAIL_FROM` | The email provider's SMTP login and the sender (below, "Email") |
| `MAIL_WEBHOOK_TOKEN` | `openssl rand -hex 32`, also set as the header of the email provider's webhook (below, "Bounces and complaints") |
| `EXPORTS_S3_*` | Optional: the exports bucket and its key (above, "Object storage") |
| `STRIPE_SECRET_KEY`, `STRIPE_WEBHOOK_SECRET`, `STRIPE_PRICES` | Optional: billing through Stripe (above, "Billing") |

The server pulls the images from GHCR. While the packages are private, log in once with a token that has only `read:packages`: `docker login ghcr.io -u <user>` on the server, with the token as the password.

## The deploy user

Deploys run as a user without root rights, for example `deploy`, which is in the `docker` group and owns `/opt/openmetrics` and `/etc/openmetrics/prod.env`. It logs in with an SSH key only. The GHCR login above is made as this user.

## First start

On the server, as the deploy user, with the repository's `deploy` directory copied to `/opt/openmetrics` (at least `docker-compose.prod.yml`, `docker-compose.prod-app.yml`, `deploy.sh` and `caddy/Caddyfile`) and the environment file in place, deploy a commit:

```bash
/opt/openmetrics/deploy.sh <commit SHA>
```

The first deploy starts Caddy and the databases, then the blue color. The backend applies the database migrations when it starts. Then check:

```bash
curl -sI https://<DOMAIN>/login | grep -i strict-transport      # HTTPS with HSTS
curl -s -o /dev/null -w '%{http_code}\n' http://<DOMAIN>/      # 308: redirect to HTTPS
curl -s -X POST https://<DOMAIN>/t/v1/events -d '{}'           # the backend's problem details: missing_key
docker logs openmetrics-prod-caddy-1 2>&1 | grep -c remote_ip   # 0
```

Then sign up through the web app, create a site and send it a pageview. It should show on the dashboard.

## Deploying

A restart would turn tracking requests away, and browsers do not send them again, so a new version starts next to the running one ([ADR 011](adr/011-docker-compose-zero-downtime.md)). [`deploy/deploy.sh <commit SHA>`](../deploy/deploy.sh):

1. starts Caddy and the databases if they are not running. It never recreates them, because that would interrupt traffic;
2. starts the web app and the backend of the new version in the color that is not serving, and waits until both are healthy (at most `WAIT_SECONDS`, 300). The backend's health check gives it 3 minutes to start, because it starts while the old one serves: in a test with a busy CPU it needed more than the 90 seconds allowed before. If they do not get healthy, it removes them and stops with an error: the running color keeps serving;
3. switches Caddy: it rewrites `caddy/active.caddy` (`import routes green`) and runs `caddy reload`. Caddy keeps its connections and lets requests in progress finish on the old color;
4. waits `DRAIN_SECONDS` (10), then stops the old color. Its backend stops accepting connections and finishes the requests it has (graceful shutdown, at most 30 seconds; Docker waits 45).

Only one deploy runs at a time; an interrupted one leaves `/opt/openmetrics/.deploy.lock`, which must then be removed by hand.

- **Rollback:** deploy the previous commit the same way. Database migrations follow expand → migrate → contract ([ADR 004](adr/004-clickhouse-and-postgresql.md)): both versions run side by side for a minute, and the previous version must keep working with the new schema.
- **Which version runs:** `docker ps --format '{{.Names}} {{.Image}}'` shows the color and the commit; `cat /opt/openmetrics/caddy/active.caddy` shows the color that gets the traffic.
- **Changing Caddy or the databases** (a new image or setting in `docker-compose.prod.yml`) is not part of a deploy: `docker compose -f docker-compose.prod.yml --env-file /etc/openmetrics/prod.env up -d --wait` recreates what changed, and tracking requests fail for the seconds a restart of Caddy or a database takes. A change to the Caddyfile alone needs no restart: every deploy reloads it.

**Tested** by [`deploy/test-deploy.sh`](../deploy/test-deploy.sh), in CI ("Production deploy (zero downtime)") and locally: with the production Compose files, it deploys a second version, a version whose backend never becomes healthy, and the first version again, while [`deploy/send-events.mjs`](../deploy/send-events.mjs) sends tracking events through Caddy without pause on 16 kept-alive connections. Caddy closes idle connections when it reloads, so a request just sent on one can be reset before any answer; the script sends it once more on a new connection, as browsers and the tracker do, and reports how often in `retried`. Any other reset or a non-`202` answer fails the test. In December 2026, 6,045 requests in 2.5 minutes all got `202`, ClickHouse held all 6,045 events, and the failed version was removed while the other color kept serving. The same test with the old color stopped before the switch (a plain restart) got 1,918 `502` answers and 4 reset connections.

What the test does not show: tracking requests finish in milliseconds, so none were still running on the old color when it stopped, even with no drain time and the backend's graceful shutdown turned off. The drain time and the graceful shutdown are there for slower requests. The test also runs on one machine without a real network or certificate; the check on the production VM is in issues.md, entry 28.

## Deploying from GitHub

[`.github/workflows/deploy.yml`](../.github/workflows/deploy.yml) deploys a release when a tag `v*` is pushed: it checks that the tagged commit's images are in GHCR, copies the Compose files, `deploy.sh` and the Caddyfile to `/opt/openmetrics`, runs `deploy.sh` over SSH, and checks the sign-in page and the tracking endpoint at the public URL. To deploy an older release again (a rollback), run the workflow by hand on that tag: *Actions* → *Deploy to production* → *Run workflow*, with the tag under *Use workflow from*.

```bash
git tag -a v0.1.0 -m "v0.1.0" <commit on main whose CI passed> && git push origin v0.1.0
```

It needs the GitHub environment `production` (*Settings* → *Environments*), where required reviewers can also be set:

| Name | Kind | Value |
| --- | --- | --- |
| `PRODUCTION_SSH_KEY` | Secret | The private key of the deploy user's SSH key, used for nothing else |
| `PRODUCTION_SSH_KNOWN_HOSTS` | Secret | The server's host key line, from `ssh-keyscan <host>` checked against the server's own fingerprint |
| `PRODUCTION_SSH_TARGET` | Variable | `deploy@<host>` |
| `PRODUCTION_DOMAIN` | Variable | The public host name, as `DOMAIN` |

Staging is deployed on every push to `main` by Coolify ([staging.md](staging.md#deploying)), not by this workflow.
