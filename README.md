# Open Metrics

A privacy-friendly website analytics dashboard built with Next.js, React, TypeScript, Tailwind CSS and shadcn/ui.

<p align="center">
  <img src="docs/images/dashboard-laptop.svg" alt="The Open Metrics dashboard on a laptop, showing a website on the staging environment. The page scrolls down and back up." width="900">
</p>

## Pages

| Route | What it shows |
| --- | --- |
| `/` | Dashboard: visitors, average daily visitors, pageviews, custom events, traffic trend, visitors by country, top pages, devices and recent events. Fits the browser window on desktop screens. |
| `/websites` | Tracked websites, with a form to add more |
| `/events` | Event totals, events trend, breakdown by event, page and source, and recent events. Includes a "Send Test Event" button. |
| `/explorer` | Event Explorer: search and filter events by name, time range and website, then inspect each event's payload and headers |
| `/goals` | Goals, conversions and conversion rate, with a form to create goals |
| `/reports` | Overview, Acquisition, Engagement, Conversions and Custom reports, with CSV and JSON export |
| `/developers` | Tracking script snippets, quick start and API endpoints |
| `/billing` | Current plan, monthly usage and usage history |
| `/settings` | Account, privacy, team, integrations and notification settings |

The Websites page and each website's settings read and change real data through the backend API. The other pages show contract fixtures or sample data until their APIs exist, and say so on the page; see [Data in the web app](#data-in-the-web-app).

## Getting started

### Prerequisites

| Tool | Version | Needed for |
| --- | --- | --- |
| [Node.js](https://nodejs.org) | 24 (see `.nvmrc`) | Everything |
| [pnpm](https://pnpm.io) | pinned in `package.json`; `corepack enable` installs it | Everything |
| JDK | 25 (see `.sdkmanrc`; with [SDKMAN!](https://sdkman.io) run `sdk env install`) | `pnpm dev:all`, the backend |
| [Docker](https://docs.docker.com/get-docker/) with Compose v2 | Docker Desktop or Docker Engine | `pnpm dev:all`, the local services, backend integration tests |

### Quick path: web app only

```bash
corepack enable
pnpm install
pnpm dev
```

Open http://localhost:3000. The web app answers from the contract fixtures (see [Data in the web app](#data-in-the-web-app)), and without an identity provider you are signed in as the contract's example user; no Java or Docker needed. Once `apps/web/.env.local` has the identity provider's settings (`pnpm identity:setup` or `pnpm dev:all`), `pnpm dev` signs in with Zitadel ([docs/identity.md](docs/identity.md#web-app)).

### Full stack: one command

```bash
corepack enable
pnpm install
pnpm dev:all
```

`pnpm dev:all` ([tools/dev-all.mjs](tools/dev-all.mjs)) checks the prerequisites and the ports, starts the local services in Docker and waits until they are healthy, configures the identity provider ([docs/identity.md](docs/identity.md)), then runs the backend and the web app side by side with prefixed output (`[backend]`, `[web]`). Once both answer it prints:

| What | Where |
| --- | --- |
| Web app | http://localhost:3000 |
| Backend health | http://localhost:8080/actuator/health |
| Zitadel console (identity provider) | http://localhost:8081/ui/console, `admin@openmetrics.localhost` / `Password1!` |
| Mailpit (mail catcher) | http://localhost:8025 |
| PostgreSQL | `localhost:5432`, `openmetrics` / `openmetrics` |
| ClickHouse | `localhost:8123` (HTTP), `localhost:9000` (native), `openmetrics` / `openmetrics` |

Sign in on the web app with a Zitadel account (register one on the hosted page; the verification code arrives in Mailpit). The web app still answers from the contract fixtures until it calls the backend's API; the backend applies the database migrations on startup.

Ctrl+C stops the backend and the web app. The local services keep running, so the next start is fast; stop them with `pnpm stack:down` (add `-v` to the Compose command to also delete their data). `pnpm stack:up` starts only the local services. Ports, credentials and more: [deploy/README.md](deploy/README.md).

### Troubleshooting

| Problem | Fix |
| --- | --- |
| `Port 3000 (web)` or `Port 8080 (backend) is already in use` | Another process listens there. Find it with `lsof -nP -iTCP:3000 -sTCP:LISTEN` and stop it, or use other ports: `WEB_PORT=3001 BACKEND_PORT=8090 pnpm dev:all`. The local services need 5432, 8123, 9000, 8081, 8025 and 1025; see [deploy/README.md](deploy/README.md) |
| `The web app already runs in another next dev` | Next.js allows one dev server per app, whatever the port, so `WEB_PORT` does not help. Stop the other one (Ctrl+C in its terminal, or `kill <PID>` with the PID from the message) and start again |
| `Docker is not running` | Start Docker Desktop (or the Docker daemon) and run the command again |
| `JDK 25 is required` | Install it (`sdk env install`), or point `JAVA_HOME` and `PATH` at a JDK 25 |
| `pnpm: command not found` or a pnpm version warning | Run `corepack enable` (once per Node.js installation) |
| The first run takes several minutes | Expected: Docker pulls the images and Maven downloads itself and the dependencies. Later starts take seconds |
| `The local stack did not become healthy` | Look at the logs with `docker compose -f deploy/docker-compose.yml logs`; to start from scratch, `docker compose -f deploy/docker-compose.yml down -v` |
| The backend exits during startup | Read the `[backend]` lines above the exit; usually a database that was reset while the backend ran, or a port clash |

## Scripts

Run these from the repository root. [Turborepo](https://turborepo.com) runs each task in every workspace package that defines it.

| Command | Description |
| --- | --- |
| `pnpm dev` | Start the web app's development server, on the contract fixtures |
| `pnpm dev:all` | Start the local services, the backend and the web app (see [Full stack](#full-stack-one-command)) |
| `pnpm stack:up` / `pnpm stack:down` | Start or stop the local services (Docker Compose) |
| `pnpm identity:setup` | Configure the local Zitadel (project, OIDC client, login policy, branding) and write the client credentials to `apps/web/.env.local` ([docs/identity.md](docs/identity.md)) |
| `pnpm build` | Create a production build (standalone output). Also regenerates `packages/api-client` if `contracts/openapi.yaml` changed |
| `pnpm start` | Serve the production build (with the identity provider configured, also set `AUTH_TRUST_HOST=true`; see [docs/identity.md](docs/identity.md#web-app)) |
| `pnpm lint` | Run ESLint, and Redocly on the OpenAPI contract |
| `pnpm typecheck` | Generate route types and type-check |
| `pnpm test` | Run unit and component tests (Vitest + Testing Library) and the contract checks; use `pnpm --filter @openmetrics/web test:watch` for watch mode |
| `pnpm test:e2e` | Run the Playwright smoke tests with axe accessibility checks against the production build (run `pnpm build` first) |
| `pnpm test:journeys` | Run the user journeys against the full stack: Zitadel, the backend and the production build (see [User journeys](#user-journeys)) |
| `pnpm generate` | Regenerate code from the contracts (the API client types) |

To run a command in one package only, use a filter, for example `pnpm --filter @openmetrics/web dev`.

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

- `TRACKER_CDN_URL`: the origin of a pull CDN in front of the web app that delivers the script ([docs/production.md](docs/production.md), "Tracker CDN"). Without it the script comes from `AUTH_URL` (`http://localhost:3000` without it).
- `TRACKING_API_URL`: the public origin of the backend, which receives the events (`data-api`). Development falls back to `BACKEND_URL` or `http://localhost:8080`. In production without it, the script sends to its own origin; with a CDN, the snippet names `AUTH_URL` instead.

Data the contract does not cover yet (retention choices, team, integrations) lives in `src/lib/data/mock-only.ts`, with a TODO naming the phase and issue that replace it.

## Backend

`services/backend` is the Spring Boot modular monolith (Java 25, Spring Boot 4), built with Maven (wrapper `services/backend/mvnw`). It needs PostgreSQL and ClickHouse (the local services above; `pnpm dev:all` starts them and the backend) to start, and Docker for its integration tests. It requires JDK 25 (see `.sdkmanrc`; with [SDKMAN!](https://sdkman.io) run `sdk env install`).

Run these from `services/backend`:

| Command | Description |
| --- | --- |
| `./mvnw verify` | Generate the API interfaces from `contracts/openapi.yaml`, compile, run the unit and integration tests (Docker) and build the executable jar (`target/backend.jar`) |
| `./mvnw test` | Run the unit and module boundary tests only (no Docker) |
| `./mvnw spring-boot:run` | Start the backend on http://localhost:8080 |
| `docker build -f Dockerfile -t openmetrics-backend ../..` | Build the container image (the context is the repository root, for `contracts/`) |
| `scripts/smoke-test.sh openmetrics-backend all` | Run the image against the local PostgreSQL and ClickHouse and wait until it reports UP with the migrations applied |

See [services/backend/README.md](services/backend/README.md) for configuration and roles.

## Repository layout

The repository is a pnpm + Turborepo monorepo. See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), section 19.2, for the full target layout.

```
apps/
  web/            Next.js dashboard (@openmetrics/web)
services/
  backend/        Spring Boot modular monolith (Maven project)
packages/
  api-client/     Types and client generated from the OpenAPI contract (@openmetrics/api-client)
  tracker/        Browser tracking script (@openmetrics/tracker)
contracts/        OpenAPI contract and tracking protocol schema
db/               Flyway migrations for PostgreSQL and ClickHouse (see db/README.md)
deploy/           Docker Compose files
tools/            Development scripts (dev-all.mjs: the one-command setup)
docs/             Architecture, metric glossary (metrics.md), ADRs, staging guide (staging.md), operations (operations.md) and other documentation
```

## Web app structure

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
    messages.ts        All user-facing strings and formatters
    dashboard-data.ts  Prototype sample data, still used by pages without an API (labelled "Sample data")
    app-data.ts        Prototype sample data for the other pages (same)
```

**Security headers** ([`lib/security-headers.ts`](apps/web/src/lib/security-headers.ts)): every page has a Content Security Policy that allows scripts, styles and requests from the site itself only, and forms to the identity provider ([ADR 020](docs/adr/020-content-security-policy.md) explains why inline scripts are allowed). Every response has HSTS, `nosniff`, `X-Frame-Options: DENY`, a referrer and a permissions policy; the session cookie is HTTP-only, `SameSite=Lax` and, over HTTPS, `Secure`. CI scans the web image with the OWASP ZAP baseline and fails on any high finding; staging is scanned every week (`.github/workflows/zap-staging.yml`).

User-facing text lives in `apps/web/src/lib/messages.ts`, ready for translation. Theme colours and font weights are defined in `apps/web/src/app/globals.css`.
