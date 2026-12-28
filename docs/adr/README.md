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
| [014](014-delivery-guarantees.md) | Delivery guarantees: accepted means stored, no exactly-once claim | Accepted |
| [015](015-deletion-lifecycle-and-retention.md) | Deletion lifecycle and retention enforcement | Accepted |
| [016](016-usage-ledger.md) | The usage ledger is the only basis for billing | Accepted |
| [017](017-api-surfaces-and-credentials.md) | Four API surfaces and separate credential types | Accepted |
| [018](018-delivery-workflow.md) | Trunk-based development, Conventional Commits, release-please and a per-phase definition of done | Accepted |
| [019](019-clickhouse-ordering-key.md) | ClickHouse ordering key: the benchmarked hypothesis `(site_id, environment, local_date, name, timestamp)`, no skip indexes or projection | Accepted |
| [020](020-content-security-policy.md) | Content Security Policy without nonces while pages are partially prerendered: scripts from this site with inline ones allowed, every other directive strict | Accepted |
| [021](021-job-runner.md) | A small PostgreSQL job runner of our own (`FOR UPDATE SKIP LOCKED`, leases, retries with backoff) behind the `jobs` module | Accepted |
| [022](022-plans-limits-and-prices.md) | Plans, limits and prices: production events billed, other environments a tenth on top; Free, Starter, Team, Business; 80 % soft limit and 7-day grace; early access ends 60 days after paid plans start | Accepted |

## Writing an ADR

1. Copy [template.md](template.md) to the next free number, for example `021-json-property-storage.md`.
2. Fill in context, decision and consequences, with status **Proposed**, and open a pull request.
3. When the pull request is merged, the status is **Accepted**. Add the ADR to the table above and link it in section 20.3 of ARCHITECTURE.md.
4. ADRs are not rewritten after acceptance. To change a decision, write a new ADR and set the old one to **Superseded by NNN** (with a link to the new ADR).
