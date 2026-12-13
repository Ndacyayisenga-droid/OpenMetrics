# Open Metrics

A privacy-friendly website analytics dashboard built with Next.js, React, TypeScript, Tailwind CSS and shadcn/ui.

## Pages

| Route | What it shows |
| --- | --- |
| `/` | Dashboard: visitors, pageviews, conversions, traffic trend, visitors by country, top pages, devices and recent events. Fits the browser window on desktop screens. |
| `/websites` | Tracked websites, with a form to add more |
| `/events` | Event totals, events trend, breakdown by event, page and source, and recent events. Includes a "Send Test Event" button. |
| `/explorer` | Event Explorer: search and filter events by name, time range and website, then inspect each event's payload and headers |
| `/goals` | Goals, conversions and conversion rate, with a form to create goals |
| `/reports` | Overview, Acquisition, Engagement, Conversions and Custom reports, with CSV and JSON export |
| `/developers` | Tracking script snippets, quick start and API endpoints |
| `/billing` | Current plan, monthly usage and usage history |
| `/settings` | Account, privacy, team, integrations and notification settings |

All data is currently mock data from `apps/web/src/lib/dashboard-data.ts` and `apps/web/src/lib/app-data.ts`. Changes made in the UI, such as added websites, goals or test events, are kept in memory and reset on reload.

## Getting started

Requires Node.js 24 (see `.nvmrc`) and pnpm (version pinned in `package.json`).

```bash
corepack enable
pnpm install
pnpm dev
```

Open http://localhost:3000.

### Local services

PostgreSQL, ClickHouse, the identity provider (Zitadel) and a mail catcher (Mailpit) run in Docker:

```bash
docker compose -f deploy/docker-compose.yml up -d --wait
```

Ports, default credentials and troubleshooting: [deploy/README.md](deploy/README.md).

## Scripts

Run these from the repository root. [Turborepo](https://turborepo.com) runs each task in every workspace package that defines it.

| Command | Description |
| --- | --- |
| `pnpm dev` | Start the development server |
| `pnpm build` | Create a production build (standalone output). Also regenerates `packages/api-client` if `contracts/openapi.yaml` changed |
| `pnpm start` | Serve the production build |
| `pnpm lint` | Run ESLint, and Redocly on the OpenAPI contract |
| `pnpm typecheck` | Generate route types and type-check |
| `pnpm test` | Run unit and component tests (Vitest + Testing Library) and the contract checks; use `pnpm --filter @openmetrics/web test:watch` for watch mode |
| `pnpm test:e2e` | Run the Playwright smoke tests with axe accessibility checks against the production build (run `pnpm build` first) |
| `pnpm generate` | Regenerate code from the contracts (the API client types) |

To run a command in one package only, use a filter, for example `pnpm --filter @openmetrics/web dev`.

## End-to-end tests

`apps/web/e2e` holds Playwright smoke tests: for every page (Dashboard, Websites, Events, Explorer, Goals, Reports, Developers, Billing, Settings, Docs, Community and the 404 page), at desktop (1280 px) and mobile (Pixel 7) widths, they check that

- the page answers with the expected status and shows its heading (from `messages.ts`) in the `main` landmark,
- there are no browser errors and no horizontal overflow,
- [axe](https://github.com/dequelabs/axe-core) reports no serious or critical WCAG 2.2 A/AA violations.

They run against `next start` with the Mock Service Worker handlers, so build first:

```bash
pnpm build
pnpm --filter @openmetrics/web exec playwright install chromium   # once
pnpm test:e2e
```

Playwright starts the server on port 3100 (`E2E_PORT` to change it) or reuses one already running there. On failure, open the report with `pnpm --filter @openmetrics/web exec playwright show-report`; in CI it is uploaded as the `playwright-report` artifact.

## Data in the web app

Pages load their data on the server through `apps/web/src/lib/data`, which calls the backend with the client generated from `contracts/openapi.yaml` and maps the responses to component props.

Until the backend exists, [Mock Service Worker](https://mswjs.io) answers those calls. `pnpm dev` and `pnpm start` set `API_MOCKING=enabled`, and `src/instrumentation.ts` then starts the handlers in `src/mocks`:

- every operation of the contract has a handler that returns the contract's example response (generated into `@openmetrics/api-client`);
- `src/mocks/seeds.ts` replaces the examples the Phase 1 pages show with richer prototype data, in the same contract types.

Tests use the same handlers (`vitest.setup.ts`); override them per test with `server.use(...createHandlers({ ... }))`. To use a real backend, start the web app without `API_MOCKING` and with `BACKEND_URL`, for example `BACKEND_URL=http://localhost:8080 pnpm --filter @openmetrics/web exec next dev`.

Data the contract does not cover yet (recent events, plan, team, integrations) lives in `src/lib/data/mock-only.ts`, with a TODO naming the phase and issue that replace it.

## Backend

`services/backend` is the Spring Boot modular monolith (Java 25, Spring Boot 4), built with Maven (wrapper `services/backend/mvnw`). It needs PostgreSQL and ClickHouse (the local services above) to start, and Docker for its integration tests. It requires JDK 25 (see `.sdkmanrc`; with [SDKMAN!](https://sdkman.io) run `sdk env install`).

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
contracts/        OpenAPI contract and tracking protocol schema
db/               Flyway migrations for PostgreSQL and ClickHouse (see db/README.md)
deploy/           Docker Compose files
tools/            Generators, golden datasets, benchmarks, load tests
docs/             Architecture, metric glossary (metrics.md), ADRs and other documentation
```

## Web app structure

```
apps/web/src/
  app/                 Routes (App Router)
  components/
    common/            Shared building blocks (panels, charts, providers)
    layout/            Sidebar and top bar
    dashboard/, events/, explorer/, goals/, reports/, websites/,
    settings/, developers/, billing/   Page-specific components
    ui/                shadcn/ui components
  lib/
    messages.ts        All user-facing strings and formatters
    dashboard-data.ts  Mock data for the dashboard
    app-data.ts        Mock data for the other pages
```

User-facing text lives in `apps/web/src/lib/messages.ts`, ready for translation. Theme colours and font weights are defined in `apps/web/src/app/globals.css`.
