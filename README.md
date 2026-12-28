# Open Metrics

[![CI](https://github.com/Ndacyayisenga-droid/OpenMetrics/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/Ndacyayisenga-droid/OpenMetrics/actions/workflows/ci.yml?query=branch%3Amain)
[![CodeQL](https://github.com/Ndacyayisenga-droid/OpenMetrics/actions/workflows/codeql.yml/badge.svg?branch=main)](https://github.com/Ndacyayisenga-droid/OpenMetrics/actions/workflows/codeql.yml?query=branch%3Amain)
[![Release](https://github.com/Ndacyayisenga-droid/OpenMetrics/actions/workflows/release.yml/badge.svg?branch=main)](https://github.com/Ndacyayisenga-droid/OpenMetrics/actions/workflows/release.yml?query=branch%3Amain)
[![ZAP scan (staging)](https://github.com/Ndacyayisenga-droid/OpenMetrics/actions/workflows/zap-staging.yml/badge.svg)](https://github.com/Ndacyayisenga-droid/OpenMetrics/actions/workflows/zap-staging.yml)
[![License: EPL-2.0](https://img.shields.io/badge/license-EPL--2.0-blue.svg)](LICENSE)

Open Metrics is privacy-friendly website analytics. Add a small tracking script to your website and see who visits, where they come from, which pages they read and which goals they reach, without cookies and without storing IP addresses or other personal data.

<p align="center">
  <img src="docs/images/dashboard-laptop.svg" alt="The Open Metrics dashboard on a laptop, showing a website on the staging environment. The page scrolls down and back up." width="900">
</p>

## What it does

- **Dashboard:** visitors, visits, pageviews, bounce rate, traffic over time, countries, top pages, devices, and browsers and operating systems, for any date range, with comparisons and filters.
- **Live view, events and goals:** visitors right now, custom events with their properties, goals, conversions and funnels.
- **Event quality:** event schemas, an Event Explorer, and the events that were rejected and why.
- **Reports and API:** ready-made reports with CSV and JSON export, and a read API with API keys.
- **SDKs:** the browser tracker and packages for React, Next.js, Vue and Node.js, plus a CLI that checks events before you ship.
- **Privacy by design:** no cookies, no stored IP addresses, a daily changing salt for counting visitors, and personal data kept out of events.

It is built as a Next.js web app ([`apps/web`](apps/web)) and a Spring Boot backend ([`services/backend`](services/backend)), with PostgreSQL for settings and ClickHouse for events. The full design is in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Prerequisites

| Tool | Version | Needed for |
| --- | --- | --- |
| [Node.js](https://nodejs.org) | 26 (see `.nvmrc`) | Everything |
| [pnpm](https://pnpm.io) | pinned in `package.json`; `corepack enable` installs it | Everything |
| JDK | 25 (see `.sdkmanrc`; with [SDKMAN!](https://sdkman.io) run `sdk env install`) | The backend |
| [Docker](https://docs.docker.com/get-docker/) with Compose v2 | Docker Desktop or Docker Engine | The backend and its databases |

## Run the web app only

```bash
corepack enable
pnpm install
pnpm dev
```

Open http://localhost:3000. Without a backend the web app shows sample data and signs you in as an example user, so no Java or Docker is needed.

## Run the full stack

```bash
corepack enable
pnpm install
pnpm dev:all
```

This starts PostgreSQL, ClickHouse, the identity provider (Zitadel) and a mail catcher in Docker, then runs the backend and the web app side by side. When everything is ready:

| What | Where |
| --- | --- |
| Web app | http://localhost:3000 |
| Backend health | http://localhost:8080/actuator/health |
| Zitadel console | http://localhost:8081/ui/console |
| Mailpit (mail catcher) | http://localhost:8025 |

Register an account on the sign-in page; the verification code arrives in Mailpit. Ctrl+C stops the backend and the web app; `pnpm stack:down` stops the Docker services. Ports and credentials: [deploy/README.md](deploy/README.md).

## Build and test

Run these from the repository root:

| Command | What it does |
| --- | --- |
| `pnpm build` | Production build of every package |
| `pnpm start` | Serve the web app's production build |
| `pnpm lint` | ESLint, and checks of the API contract |
| `pnpm typecheck` | Type-check every package |
| `pnpm test` | Unit and component tests |
| `pnpm test:e2e` | Browser tests with accessibility checks (run `pnpm build` first) |
| `pnpm test:journeys` | End-to-end user journeys against the full stack |

**TypeScript versions:** `tsc` (and so `pnpm typecheck` and the packages' builds) is TypeScript 7. TypeScript 7 has no JavaScript API like TypeScript 5 had, so Next.js, typescript-eslint and openapi-typescript use the TypeScript 6 API: in `apps/web`, `apps/admin` and `packages/api-client` the package named `typescript` is the alias `npm:@typescript/typescript6` (its compiler is `tsc6`), and TypeScript 7 is installed as `@typescript/native`. Keep this until those tools support TypeScript 7's API.

The backend builds and tests with Maven, from `services/backend`:

| Command | What it does |
| --- | --- |
| `./mvnw verify` | Compile, run the unit and integration tests (needs Docker) and build `target/backend.jar` |
| `./mvnw spring-boot:run` | Start the backend on http://localhost:8080 |

## Learn more

- [docs.open-metrics.com](https://docs.open-metrics.com): the user documentation: what Open Metrics is and how to add it to your website (source in [`docs-site/`](docs-site), see [docs/docs-site.md](docs/docs-site.md))
- [apps/web/README.md](apps/web/README.md): the web app's structure, tests and data loading
- [apps/admin/README.md](apps/admin/README.md) and [docs/admin.md](docs/admin.md): the internal admin console for staff and the Admin API
- [services/backend/README.md](services/backend/README.md): backend configuration
- [infra/tofu](infra/tofu) and [docs/infrastructure.md](docs/infrastructure.md): production's server, firewall, DNS and buckets as OpenTofu code
- [docs/runbooks.md](docs/runbooks.md) and [docs/supply-chain.md](docs/supply-chain.md): incidents and on-call, and the images' SBOMs and signatures
- [docs/accessibility.md](docs/accessibility.md): the accessibility audit of the main journeys and its findings
- [docs/support.md](docs/support.md): how customers reach support, response times, and how support access is used
- [docs/](docs): architecture, metric definitions, operations and deployment
- [CONTRIBUTING.md](CONTRIBUTING.md): how to contribute

## License

[Eclipse Public License 2.0](LICENSE)
