# 001. Monorepo for the product

- **Status:** Accepted
- **Date:** 2026-12-13
- **Related:** [ARCHITECTURE.md](../ARCHITECTURE.md) sections 19.1 and 19.2; issue #27

## Context

Open Metrics consists of a web dashboard, a backend, a browser tracker, a generated API client, later SDKs, a CLI, an admin console and a documentation site. All of them depend on the same contracts (`contracts/openapi.yaml`, `contracts/tracking-protocol.schema.json`) and many changes cut across several of them: a new endpoint touches the contract, the backend, the generated client, the mock fixtures and the dashboard.

The product is built by one developer at the start. Every additional repository adds its own CI, releases, dependency updates and permissions, and cross-repository changes need coordinated pull requests and version bumps.

Options considered:

1. One repository per component (polyrepo).
2. One product monorepo, with a few extra repositories only where they have a different audience, visibility or lifecycle.

## Decision

We keep the product in **one monorepo** (`openmetrics`) with the layout in section 19.2:

- `apps/` (web, later admin and docs), `services/backend`, `packages/` (tracker, api-client, later SDKs and CLI), `contracts/`, `db/` (Flyway migrations for PostgreSQL and ClickHouse), `deploy/`, `tools/` and `docs/`.
- The JavaScript side is a **pnpm workspace** orchestrated with **Turborepo**; the backend is a self-contained **Maven** project in `services/backend` with its own wrapper.
- A change that spans contract, backend and frontend lands in **one pull request**, and CI runs only the jobs whose paths changed.

Additional repositories are created only when needed, for things with a different visibility or lifecycle: `.github` (organization profile), `infrastructure` (private, Phase 1), `website` (Phase 5), `helm-charts` (Phase 7) and SDKs for other languages and plugins (Phase 8).

## Consequences

- Contract changes are atomic: the compiler and the tests catch a mismatch between contract, backend and frontend in the same pull request.
- One place for issues, CI, documentation, ADRs and the definition of done.
- CI needs path filters so that a frontend change does not run the backend jobs (in place in `.github/workflows/ci.yml`).
- Two toolchains (Node.js and Java) live side by side; contributors need both for the full stack. `pnpm dev` keeps a web-only path that needs neither Java nor Docker.
- Deployment configuration with environment details stays out of this public repository (`infrastructure`).
