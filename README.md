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
| `pnpm generate` | Regenerate code from the contracts (the API client types) |

To run a command in one package only, use a filter, for example `pnpm --filter @openmetrics/web dev`.

## Repository layout

The repository is a pnpm + Turborepo monorepo. See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), section 19.2, for the full target layout.

```
apps/
  web/            Next.js dashboard (@openmetrics/web)
services/         Backend services (Spring Boot backend from Phase 0)
packages/
  api-client/     Types and client generated from the OpenAPI contract (@openmetrics/api-client)
contracts/        OpenAPI contract and tracking protocol schema
db/               Flyway migrations for PostgreSQL and ClickHouse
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
