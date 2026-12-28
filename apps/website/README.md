# Website

The public website of Open Metrics (C10): home, features, pricing, the legal pages and the status page. A Next.js app
with plain CSS and no client-side JavaScript of its own; every page except pricing and status is prerendered.

## Pages

| Path | Content |
| --- | --- |
| `/` | What Open Metrics is, and links to sign up and to the docs |
| `/features` | What it does, in groups |
| `/pricing` | The plans and what each includes, from the backend's `GET /api/v1/public/plans` (cached for an hour). Prices are added when paid plans start (#382) |
| `/status` | Each component's state, checked when the page is requested, and the incident notes in [`src/content/incidents.ts`](src/content/incidents.ts) |
| `/imprint`, `/terms`, `/privacy`, `/dpa`, `/subprocessors` | The legal pages. Until counsel has approved their texts (#401) they say what they will cover; the sub-processors are listed from [docs/legal/privacy-assessment.md](../../docs/legal/privacy-assessment.md) |
| `/signup`, `/docs` | Redirects to the dashboard's sign-in page (which offers to create an account) and to the documentation site |

The status page checks the public origins the way [tools/uptime.mjs](../../tools/uptime.mjs) does, plus the API:

| Component | Up when |
| --- | --- |
| Event collection | `POST /t/v1/events` answers anything but a server error |
| API | `GET /api/v1/sites/status-check/stats/aggregate` with an unknown secret key answers anything but a server error (401 from the backend) |
| Dashboard | `GET /login` answers 200 |

A 502, 503 or 504 comes from the reverse proxy when the service behind it is down. Write an incident note when a
component is down for longer than a few minutes, and keep it until it is resolved ([docs/operations.md](../../docs/operations.md), "Status page").

## Settings

Read at request time, so one image serves every environment:

| Variable | Meaning | Default |
| --- | --- | --- |
| `APP_URL` | The dashboard, for signing up | `https://app.open-metrics.com` |
| `DOCS_URL` | The documentation site | `https://docs.open-metrics.com` |
| `BACKEND_URL` | The backend on the private network, for the plans | unset: pricing says the plans can't be shown |
| `STATUS_ORIGIN` | The dashboard's public origin, which the status page checks | unset: every component is "Not checked" |
| `STATUS_API_ORIGIN` | The public origin of event collection and the API, where it is not the dashboard's (staging) | `STATUS_ORIGIN` |

## Scripts

```bash
pnpm --filter @openmetrics/website dev        # http://localhost:3200
pnpm --filter @openmetrics/website test       # unit tests (Vitest)
pnpm --filter @openmetrics/website build
pnpm --filter @openmetrics/website test:e2e   # after a build: every page, links, plans, status, headers, axe
docker build -f apps/website/Dockerfile -t openmetrics-website .
apps/website/scripts/smoke-test-image.sh openmetrics-website   # the image's pages, redirects and headers
```

The end-to-end tests start a mock backend ([e2e/mock-backend.mjs](e2e/mock-backend.mjs)) for the plans and the
status checks.

## Privacy and security

No cookies, no analytics, nothing loaded from other sites. Every response has a Content Security Policy that allows
the site itself only, HSTS, `X-Frame-Options: DENY`, `nosniff`, a referrer and a permissions policy.
