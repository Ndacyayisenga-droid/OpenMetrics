# Architecture Decision Records

Each significant technical decision is recorded here as `NNN-short-title.md`, so that the reasons behind the architecture do not depend on chat history or memory. The planned ADRs are listed in [docs/ARCHITECTURE.md](../ARCHITECTURE.md), section 20.3.

| ADR | Decision | Status |
| --- | --- | --- |
| [001](001-monorepo.md) | Monorepo for the product | Accepted |
| [002](002-nextjs-bff.md) | Next.js as backend for frontend; the browser never holds API tokens | Accepted |
| [003](003-spring-boot-modular-monolith.md) | Java 25 and Spring Boot: one modular monolith with roles | Accepted |
| [004](004-clickhouse-and-postgresql.md) | ClickHouse for analytics, PostgreSQL for transactional data | Accepted |
| [005](005-eventwriter-boundary.md) | EventWriter boundary: direct asynchronous inserts with acknowledgement | Accepted |
| [006](006-abstractions-around-real-responsibilities.md) | Abstractions only around real responsibilities | Accepted |
| [007](007-contract-first.md) | Contract-first APIs: OpenAPI and the tracking protocol | Accepted |
| [008](008-visitor-identification.md) | Visitor identification with per-site, per-local-date salts | Accepted |
| [009](009-typed-property-maps.md) | Typed property storage in typed maps | Accepted |
| [010](010-identity-provider.md) | Identity provider: managed Zitadel with standard OIDC | Accepted |
| [011](011-docker-compose-zero-downtime.md) | Docker Compose with zero-downtime deploys; Kubernetes only when triggered | Accepted |
| [012](012-scheduled-tasks-with-database-lock.md) | Scheduled tasks with a database lock first; a PostgreSQL-backed job runner in Phase 4 | Accepted |
| [013](013-problem-details-reason-codes.md) | Problem-details reason codes shared by all APIs and diagnostics | Accepted |

## Writing an ADR

1. Copy [template.md](template.md) to the next free number, for example `014-delivery-guarantees.md`.
2. Fill in context, decision and consequences, with status **Proposed**, and open a pull request.
3. When the pull request is merged, the status is **Accepted**. Add the ADR to the table above and link it in section 20.3 of ARCHITECTURE.md.
4. ADRs are not rewritten after acceptance. To change a decision, write a new ADR and set the old one to **Superseded by NNN** (with a link to the new ADR).
