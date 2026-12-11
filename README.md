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

All data is currently mock data from `src/lib/dashboard-data.ts` and `src/lib/app-data.ts`. Changes made in the UI, such as added websites, goals or test events, are kept in memory and reset on reload.

## Getting started

Requires Node.js 24 (see `.nvmrc`) and pnpm (version pinned in `package.json`).

```bash
corepack enable
pnpm install
pnpm dev
```

Open http://localhost:3000.

## Scripts

| Command | Description |
| --- | --- |
| `pnpm dev` | Start the development server |
| `pnpm build` | Create a production build (standalone output) |
| `pnpm start` | Serve the production build |
| `pnpm lint` | Run ESLint |
| `pnpm tsc --noEmit` | Type-check |

## Project structure

```
src/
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

User-facing text lives in `src/lib/messages.ts`, ready for translation. Theme colours and font weights are defined in `src/app/globals.css`.
