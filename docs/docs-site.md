# Documentation site

The public documentation at **https://docs.open-metrics.com** explains Open Metrics to website owners and developers:
what it is, how to add it to a website, and how to use it. It is built with [Zensical](https://zensical.org) from
the Markdown in [`docs-site/content`](../docs-site/content). This folder (`docs/`) stays the internal design and
operations documentation.

## Editing

- One page per file under `docs-site/content`; the menu is `nav` in [`docs-site/zensical.toml`](../docs-site/zensical.toml).
  A new page must be added there.
- Write for someone who has never seen Open Metrics: short sentences, one task per page, an example for every step.
- Copy facts from their source, not from memory: the SDK READMEs in `packages/`, the in-app guides
  (`apps/web/src/app/(docs)`), the metric glossary ([metrics.md](metrics.md)) and the reason codes
  (`contracts/reason-codes.yaml`). When those change, change the page too.
- `content/problems.md`, the error codes, is generated from `contracts/reason-codes.yaml`: change the catalogue and
  run `node contracts/scripts/problems-page.mjs`. The contract check fails when the page is out of date. The
  problem details `type` of each code (`https://docs.open-metrics.com/problems/<code>`) is redirected by the
  Caddyfile to the code's section, `/problems/#<code>`.
- `content/developers/api-reference.md`, every request a secret API key can make, is generated from
  `contracts/openapi.yaml`: change the contract and run `node contracts/scripts/api-reference.mjs`. The contract
  check fails when it is out of date.
- Addresses: the examples use the early-access service (`https://staging.open-metrics.com`,
  `https://api.staging.open-metrics.com`). Replace them everywhere when production runs again.

## Preview and build

```bash
cd docs-site
python3 -m venv .venv && . .venv/bin/activate
pip install -r requirements.txt
zensical serve                  # http://localhost:8000, rebuilds on every change
zensical build --clean --strict # writes site/; fails on broken links
```

Or with Docker only:

```bash
docker build -t openmetrics-docs docs-site
docker run --rm -p 8080:8080 openmetrics-docs   # http://localhost:8080
docs-site/smoke-test.sh openmetrics-docs        # the checks CI runs
```

The image builds the site in strict mode and serves it with Caddy on port 8080 as a non-root user, with a Content
Security Policy, HSTS and the other security headers, no access log, and no request to another site (the theme's
Google Fonts are turned off with `font = false`).

## Checks

CI's job *Docs site (build, smoke test, scan)* runs on every change under `docs-site/` and on every push to `main`:
the strict build, [`smoke-test.sh`](../docs-site/smoke-test.sh) (pages, 404 page, security headers, no Google
Fonts) and a Trivy scan of the image.

## Deployment

The site is the `docs` service of the staging application in Coolify
([`deploy/docker-compose.staging.yml`](../deploy/docker-compose.staging.yml)), so it is deployed with staging on every
push to `main` ([staging.md](staging.md), "Deploying"). Coolify builds its image on the server from the checked-out
commit: a small static build that takes under a minute and about 64 MB of memory to serve.

In Coolify, the `docs` service has the domain `https://docs.open-metrics.com`. The wildcard DNS record
`*.open-metrics.com` already points to the server, and Traefik gets the certificate on the first request.

To check it:

```sh
curl -fsSI https://docs.open-metrics.com/ | head -1   # HTTP/2 200
```
