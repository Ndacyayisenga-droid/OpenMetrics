# Web app (`@openmetrics/web`)

The Next.js dashboard. How to install and run it: the [root README](../../README.md).

## Structure

```
apps/web/src/
  app/                 Routes (App Router)
    (app)/             Dashboard pages, with sidebar and top bar; signed-in users only
    (auth)/login/      Sign-in page
    (docs)/docs/       Public documentation: installation, metric glossary, privacy, guarantees; open without signing in
    api/auth/          Auth.js endpoints (OIDC callback, sign-out, session)
  auth.ts              Auth.js configuration
  proxy.ts             Route protection, token refresh and the Content Security Policy
  components/
    common/            Shared building blocks (panels, charts, providers)
    layout/            Sidebar, top bar and skip link
    docs/              Documentation navigation, prose styles and the glossary content shared with /glossary
    dashboard/, events/, explorer/, goals/, reports/, websites/,
    settings/, developers/, billing/   Page-specific components
    ui/                shadcn/ui components
  lib/
    auth/              Sign-in mode, session cookie, token refresh, sign-in and sign-out actions
    data/              Data access layer (typed, from the contract)
    messages.ts        All user-facing strings (English) and formatters
    messages.de.ts     The German strings, one for every English key
    i18n/              Locales, the language cookie and the request's locale (initLocale)
    dashboard-data.ts  Prototype sample data, still used by pages without an API (labelled "Sample data")
    app-data.ts        Prototype sample data for the other pages (same)
```

**Security headers** ([`lib/security-headers.ts`](src/lib/security-headers.ts)): every page has a Content Security Policy that allows scripts, styles and requests from the site itself only, requests to the object storage at `OBJECT_STORAGE_URL` (Settings → Data uploads files to import there with presigned links), and forms to the identity provider ([ADR 020](../../docs/adr/020-content-security-policy.md) explains why inline scripts are allowed). Every response has HSTS, `nosniff`, `X-Frame-Options: DENY`, a referrer and a permissions policy; the session cookie is HTTP-only, `SameSite=Lax` and, over HTTPS, `Secure`. CI scans the web image with the OWASP ZAP baseline and fails on any high finding; staging is scanned every week (`.github/workflows/zap-staging.yml`).

User-facing text lives in `apps/web/src/lib/messages.ts`, with the German version of every key in `messages.de.ts` (a test fails when a key or a placeholder is missing). Routes live under the hidden `app/[lang]` segment: the proxy rewrites `/x` to `/{locale}/x`, and every page, layout and `generateMetadata` starts with `await initLocale()` so `t()` and the formatters use the request's language. Theme colours and font weights are defined in `apps/web/src/app/globals.css`.

## End-to-end tests

`apps/web/e2e` holds Playwright smoke tests: for every page (Dashboard, Websites, Events, Explorer, Goals, Reports, Developers, Billing, Settings, Docs, Community and the 404 page), at desktop (1280 px) and mobile (Pixel 7) widths, they check that

- the page answers with the expected status and shows its heading (from `messages.ts`) in the `main` landmark,
- there are no browser errors and no horizontal overflow,
- [axe](https://github.com/dequelabs/axe-core) reports no serious or critical WCAG 2.2 A/AA violations.

`e2e/keyboard.spec.ts` checks keyboard-only use of the Phase 1 pages: the first Tab reaches the "Skip to main content" link, which moves the focus to the page; every Tab stop shows a visible focus indicator; and every chart has a name and its values in a table for screen readers (`components/common/ChartDataTable.tsx`). Arrow keys show a chart's values one point at a time.

They run against `next start` with the Mock Service Worker handlers, so build first:

```bash
pnpm build
pnpm --filter @openmetrics/web exec playwright install chromium   # once
pnpm test:e2e
```

Playwright starts the server on port 3100 (`E2E_PORT` to change it) or reuses one already running there. On failure, open the report with `pnpm --filter @openmetrics/web exec playwright show-report`; in CI it is uploaded as the `playwright-report` artifact.

### User journeys

`apps/web/journeys` holds journeys that run against the real thing instead of the mocks:

- a new user signs up on Zitadel's hosted pages (with the verification code from Mailpit), adds a website, a visitor opens a page with the tracking snippet, and the event shows on the onboarding check and the dashboard;
- the user rotates the website's tracking key, changes its timezone and removes it, each checked again after a reload.

axe checks the web app's pages along the way. One command builds and starts everything, runs the journeys and removes it all again:

```bash
pnpm --filter @openmetrics/web exec playwright install chromium   # once
pnpm test:journeys
```

`tools/journeys.mjs` starts the Compose stack as its own project (`openmetrics-journeys`) on its own ports (web 3200, backend 18080, Zitadel 18081, Mailpit 18025, PostgreSQL 15432, ClickHouse 18123 and 19000), so a running `pnpm dev:all` is not touched. It needs Docker, JDK 25 and those ports free. `JOURNEYS_SKIP_BUILD=1` reuses the last backend jar and web build; further arguments go to Playwright, for example `pnpm test:journeys --headed`. On failure, the backend and web logs are in `apps/web/test-results-journeys` and the report opens with `pnpm --filter @openmetrics/web exec playwright show-report playwright-report-journeys`; in CI both are uploaded as the `journeys-report` artifact.

## Data in the web app

Pages load their data on the server through `apps/web/src/lib/data`, which calls the backend with the client generated from `contracts/openapi.yaml` and maps the responses to component props. Data belongs to the signed-in user, so it is loaded per request; a build never calls the backend.

Every call goes through one wrapper, `src/lib/api/backend.ts`:

- it sends the signed-in user's access token (from the session cookie, on the server only) to the backend at `BACKEND_URL`. `BACKEND_URL` is read at request time, so it is a runtime setting of the server, not a build argument; it defaults to `http://localhost:8080` in development, and a production server without it refuses to load data;
- it logs every failed call on the server: method, the contract's path (without ids), status, reason code, title, detail, request id and the number of field errors. Problem details never carry submitted values, and tokens are never logged;
- it turns failures into errors the error page can explain: the reason code picks the message (no access, not found, too many requests, query too large, temporarily unavailable, otherwise the general one), and the backend's request id is shown as the reference for support. Neither the error message nor a stack trace reaches the browser. A 401 means the backend refused the token, so the user is sent to sign in again.

Requests that can change something (server actions, route handlers) must come from this site: `src/proxy.ts` refuses cross-site POST, PUT, PATCH and DELETE requests (`src/lib/csrf.ts`), on top of the `SameSite=Lax` session cookie and Next.js's own check of server actions.

Without a backend, [Mock Service Worker](https://mswjs.io) answers those calls. `pnpm dev` and `pnpm start` set `API_MOCKING=enabled`, and the data layer then answers from the handlers in `src/mocks` (`src/mocks/fetch.ts`; it is handed to the API client rather than patching the global `fetch`, which `next dev` resets when it reloads server code), through the same wrapper:

- every operation of the contract has a handler that returns the contract's example response (generated into `@openmetrics/api-client`);
- `src/mocks/seeds.ts` replaces the examples the Phase 1 pages show with richer prototype data, in the same contract types.

Tests use the same handlers (`vitest.setup.ts`); override them per test with `server.use(...createHandlers({ ... }))`. To use the real backend, start the web app without `API_MOCKING`, signed in with Zitadel, for example `BACKEND_URL=http://localhost:8080 pnpm --filter @openmetrics/web exec next dev` next to `pnpm dev:all`'s backend.

### Tracking snippet

The web app serves the tracking script (`apps/web/scripts/tracker.mjs`, run first by `pnpm build` and `pnpm dev`; the copies are git-ignored):
- every release from `packages/tracker/releases` at `/s/om.<hash>.js`, cached for a year;
- the current build at `/om.js`.

Onboarding (`/onboarding`) and API & SDKs show the selected site's snippet with its production tracking key. The snippet loads the latest release (`releases/latest.json`) with its integrity hash. After changing the tracker, run `pnpm --filter @openmetrics/tracker release` and commit the new release; CI fails until you do. Two runtime settings of the web server shape the snippet:

- `TRACKER_CDN_URL`: the origin of a pull CDN in front of the web app that delivers the script ([docs/production.md](../../docs/production.md), "Tracker CDN"). Without it the script comes from `AUTH_URL` (`http://localhost:3000` without it).
- `TRACKING_API_URL`: the public origin of the backend, which receives the events (`data-api`). Development falls back to `BACKEND_URL` or `http://localhost:8080`. In production without it, the script sends to its own origin; with a CDN, the snippet names `AUTH_URL` instead.

Data the contract does not cover yet (retention choices, integrations, notifications) lives in `src/lib/data/mock-only.ts`, with a TODO naming the phase and issue that replace it.
