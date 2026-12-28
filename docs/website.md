# Website

The public website, **https://open-metrics.com** once the domain points to it (staging:
https://www.staging.open-metrics.com), tells visitors what Open Metrics is and what it costs, and holds the status and
legal pages. It is [`apps/website`](../apps/website), a Next.js app in this repository with its own image; the
[app's README](../apps/website/README.md) lists the pages, the settings and the scripts.

## What it shows

| Page | Source |
| --- | --- |
| Home, features | The text in `apps/website/src/app` |
| Pricing | `GET /api/v1/public/plans` (`listPublicPlans`): the plan new organizations get, then the plans checkout offers when Stripe billing is on, with their entitlements. Cached for an hour. Prices follow when paid plans start (#382) |
| Status | Each component checked when the page is requested ([operations.md](operations.md), "Status page"), and the incident notes in `apps/website/src/content/incidents.ts` |
| Accessibility | The accessibility statement, from [accessibility.md](accessibility.md) |
| Support | The support process of [support.md](support.md): the address, response times and support access |
| Imprint, terms, privacy, DPA, sub-processors | What each page will cover, until counsel has approved the texts (#401). The sub-processors come from [legal/privacy-assessment.md](legal/privacy-assessment.md) |

Sign up and Docs redirect to the dashboard (`APP_URL`) and the documentation site (`DOCS_URL`).

## Building and deploying

CI's *Website* job builds the app, runs the Playwright checks against a mock backend (every page at desktop and
mobile widths with axe, the plans, the status page, the redirects, the 404 page and the headers), builds the image,
smoke-tests it with the backend unreachable (`apps/website/scripts/smoke-test-image.sh`) and scans it with Trivy. On
main it pushes `ghcr.io/<owner>/openmetrics-website:<commit>`, and the staging job moves its `staging` tag with the
backend's and the web app's. Staging runs it as the `website` service of
[docker-compose.staging.yml](../deploy/docker-compose.staging.yml).

## Privacy and security

No cookies, no analytics and nothing loaded from other sites, so no consent banner is needed. Every response sends a
Content Security Policy that allows the site itself only, HSTS, `X-Frame-Options: DENY`, `nosniff`, a referrer policy
and a permissions policy; the Playwright checks and the image smoke test fail without them.
