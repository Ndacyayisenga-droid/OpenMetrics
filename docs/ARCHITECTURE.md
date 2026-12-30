# Open Metrics — Product Vision, Architecture and Phased Roadmap

**Status:** Draft v3; decisions in sections 0.2 and 21.1 (items 1–7) approved · **Last updated:** 13 December 2026

The document defines the complete product first and then splits its delivery into phases. Every phase ends with a working, tested, deployable product. The plan assumes **one developer working with AI coding assistants** and uses relative effort instead of calendar dates.

---

## Contents

0. Changes in v3 and decisions for approval
1. Principles and definition of "complete"
2. Product vision
3. Final feature inventory
4. Current state and the frontend prototype
5. Architecture
6. Analytics semantics: visitors, sessions and metrics
7. Event protocol, ingestion and delivery guarantees
8. Data model
9. Data lifecycle: retention, deletion and backups
10. API boundaries and credentials
11. Usage metering and billing
12. Technology introduction matrix
13. Phased roadmap
14. Product validation
15. Security and privacy
16. Testing and quality
17. Operations and reliability
18. Cloud and self-hosted editions
19. GitHub organization and delivery workflow
20. Dependencies, risks and architecture decisions
21. Remaining decisions and open questions

---

## 0. Changes in v3 and decisions for approval

### 0.1 What changed and why

| # | Change | Why |
| --- | --- | --- |
| 1 | Phase 1 runs **one Spring Boot application** (modular monolith) with ingestion as a separate module, instead of separate api and ingest services. The same image can later run in an "ingest" role. | Two backend services are too much to operate for one developer at the start. The module boundary keeps extraction cheap (section 5.3). |
| 2 | The identity provider is no longer assumed to be self-hosted Keycloak. Keycloak, Zitadel and managed providers are compared; the recommendation is a **managed Zitadel instance** for the cloud, with standard OIDC so the provider stays replaceable. | Running an identity platform is real operating work. The self-hosted edition still needs a self-hostable option (section 5.6). |
| 3 | The visitor model is defined explicitly. "Visitors" over a range is **the sum of daily unique visitors**, labelled as such, never "unique people". Sessions across midnight, timezone changes and daylight-saving time are specified. | A daily-rotating hash cannot identify the same person on different days. Numbers must mean what their labels say (section 6). |
| 4 | Session-based metrics (visits, bounce rate, visit duration, views per visit, entry and exit pages) move from Phase 1 to Phase 2. | They need a defined and tested session model, which arrives in Phase 2. |
| 5 | Delivery guarantees are restated honestly: "accepted" means validated and written to ClickHouse; durability is bounded by single-node storage and backups in Phase 1; there is no exactly-once claim; browser and server-side delivery are defined separately, including `sendBeacon` limits (section 7). | v1 and v2 claimed "no data loss for accepted events", which a single node cannot guarantee, and treated batch deduplication as event-level deduplication. |
| 6 | Event properties are **typed** (string, number, boolean, arrays and constrained objects) and protocol limits are defined. The Phase 1 protocol already carries event ID, schema version, timestamp policy and accepted/rejected semantics (section 7). | `Map(String, String)` loses types, which breaks validation, numeric aggregation and type generation, the core of the developer differentiator. |
| 7 | Public tracking keys, secret API keys, user tokens and dashboard permissions are clearly separated. A tracking key can never read data (section 10). | Browser keys are visible to anyone; hostname and Origin checks are abuse controls, not authentication. |
| 8 | A formal **data lifecycle**: retention expiry is distinguished from customer-requested deletion; deletion requests have states, per-store tasks, verification and an audit record; backups, exports, caches and rollups are covered (section 9). | ClickHouse TTL is not immediate deletion, and deleting raw events alone leaves derived data behind. |
| 9 | The ClickHouse ordering key is a **hypothesis to benchmark**, tied to a documented query workload. Schema evolution is additive rather than "never migrated" (section 8.3). | The best key depends on real queries and data sizes. |
| 10 | A revenue model with original currency, conversion rules, refunds and timing (section 8.5). | Otherwise revenue totals across currencies would be misleading. |
| 11 | Four API surfaces (Tracking, Management, Stats, Admin), each with its own authentication, authorization, limits and versioning. Path inconsistency resolved: ingestion only under `/t/v1/`, reading only under `/api/v1/` (section 10). | v2 mixed `/api/event` and `/api/v1/events` and listed the Stats API as public before API keys existed. |
| 12 | A **usage ledger** is recorded from Phase 1 and defines billable events. Billing no longer recounts the raw events table (section 11). | Raw events change with deletion and retention; billing records must not. |
| 13 | Abstractions are limited to real responsibilities: event storage, job execution (when jobs arrive), module boundaries and the identity provider integration. The interfaces for salt store, rate limiter, query cache and real-time feed are removed. | Interfaces built around hypothetical technologies cost effort and seldom fit when the technology arrives. |
| 14 | Accessibility and legal review are moved earlier: accessibility is checked in every phase, main journeys target WCAG 2.2 AA before the commercial launch, and the legal assessment of the privacy method is a Phase 1 exit criterion. | Both are needed before people rely on the product. |
| 15 | Phases 2 and 3 can proceed independently after Phase 1. Effort labels are marked as preliminary. | Developer analytics should not wait for the complete reporting phase. |
| 16 | New section on **product validation** with activities and measures per phase (section 14). | The roadmap was a delivery plan only; demand must be confirmed, especially for developer analytics. |
| 17 | New section on how **cloud and self-hosted editions** share one codebase and the same images (section 18). | Avoids drifting into two products. |

### 0.2 Decisions that need approval before implementation

These are the three decisions the review called out. Each has a recommendation.

**Status: all three approved as recommended on 13 December 2026** (issue #1).

| Decision | Recommendation | Consequence |
| --- | --- | --- |
| **What "unique visitors" means** | Count visitors **per site-local day**. For ranges, show "Visitors" defined as the sum of daily unique visitors (in the glossary: "a person visiting on 3 days counts 3 times"), plus "Average daily visitors". Never label it "unique people". A longer identification window is a possible later site option, only after legal assessment. | Honest and consistent numbers; lower than ideal accuracy for multi-day ranges, which is the price of the privacy model. Dashboard labels change (section 4.3). |
| **What "accepted" means** | `202 Accepted` is returned only after the event is validated and written to ClickHouse. If storage is unavailable, ingestion returns `503` and accepts nothing. Durability is limited by single-node storage and the backup schedule until replication or a durable log arrives (Phase 6). Delivery is at-least-once for server SDKs with retries and best-effort for browsers. | Customers get a guarantee we can test. Some events are lost during storage outages and deploys unless zero-downtime deploys are in place (they are a Phase 1 requirement). |
| **Initial backend deployment** | One Spring Boot application containing separate API and ingestion modules, deployed with Docker Compose. Ingestion is extracted (same image, different role) when the triggers in section 5.3 are met. | Fewer moving parts now; extraction later is a deployment change, not a rewrite. |

The other decisions that need approval are listed in section 21.

---

## 1. Principles and definition of "complete"

### 1.1 Working principles

1. **We are building a complete product, not a disposable MVP.** Important capabilities are scheduled, not dropped.
2. **Every phase ends with a working product.** It is deployed, tested and documented, and someone can use it.
3. **Foundations first, infrastructure when justified.** Security, tenant isolation, data integrity, privacy, accurate metrics and testing are foundations from day one. Message brokers, Kubernetes and distributed caches arrive when a measurable trigger is reached (section 12).
4. **Clean boundaries around real responsibilities, not hypothetical technologies.** Modules, the event-storage boundary, the job boundary and the identity integration are designed carefully. Infrastructure that might arrive later gets a refactoring when it arrives, not an interface today.
5. **Contracts before code.** The OpenAPI contract and the tracking protocol are the source of truth. The frontend prototype informs them, but its mock data is not the contract.
6. **Numbers mean exactly what their labels say.** Every metric has a written definition and a test.
7. **Promises we can test.** Delivery, deletion and retention guarantees are stated precisely and verified by automated tests.
8. **Keep the existing frontend.** Redesign only where a capability is missing or the current design blocks it.
9. **Validate with users.** Major product decisions are checked with potential customers before and after they are built (section 14).
10. **Realistic for one developer.** Few moving parts, strong automation and tests. Dates are not invented; effort is relative.

### 1.2 What "complete" means

"Complete" does **not** mean every possible feature. Open Metrics is complete when it reliably solves the problems it promises to solve, supports its intended customers, protects their data, operates commercially, and runs in every environment we promise to support.

| Dimension | Complete when |
| --- | --- |
| **Product completeness** | Website owners, marketers and developers can answer their analytics questions without another tool: traffic, acquisition, engagement, conversions, custom events, real-time activity and reporting. Developers can instrument, validate and debug events with confidence. |
| **Technical maturity** | Every metric is defined and verified against known datasets. Delivery guarantees are documented and tested, and accepted events survive single-node failures (replication or a durable log). SLOs are defined and met. Backups and disaster recovery are tested. Multi-tenancy is secure. The code is maintainable with automated tests. Self-hosters have a documented upgrade path. |
| **Business readiness** | Self-service sign-up, trials, billing and invoices, plan limits, onboarding, documentation, support processes, legal documents reviewed by counsel, status page, accessibility of main journeys, and an internal admin console for customer operations. |

### 1.3 Near-term target

The near-term target is an **early usable release**: the end of Phase 1. If a date (for example 31 January) is kept, it decides what fits inside Phase 1. It is not the deadline for the product, and it never justifies skipping Phase 1's security, privacy or data-integrity requirements.

---

## 2. Product vision

**Open Metrics is a privacy-focused web analytics platform with a first-class developer experience.**

Most privacy-friendly analytics tools stop at simple traffic dashboards. Most product-analytics tools are powerful but invasive and complex. Open Metrics aims to sit between them:

- **For website owners and marketers:** clear, accurately defined traffic, acquisition, engagement and conversion analytics, designed to work without cookies or stored IP addresses (whether consent is needed depends on jurisdiction and configuration; see section 15.4).
- **For developers:** events that behave like a well-designed API, with typed properties, schema definitions, validation, explicit feedback when an event is rejected, separate production/staging/development environments, a live Event Explorer, a testing playground, typed SDKs and a CLI.
- **For organizations:** EU-hosted cloud or self-hosted deployment from the same codebase, teams and roles, data controls (retention, deletion, export), enterprise SSO and audit capabilities.

### 2.1 Target customers

| Segment | Needs |
| --- | --- |
| Small businesses, creators, agencies | Simple setup, clear dashboards, affordable plans, multiple client sites |
| SaaS and product teams | Custom events, goals, funnels, developer tooling, APIs, environments |
| Privacy-sensitive organizations (public sector, healthcare, education, EU companies) | Data minimization, EU hosting or self-hosting, retention and deletion controls, documentation for their own compliance work |
| Enterprises | SSO, SCIM, granular permissions, audit logs, SLAs, security documentation, dedicated or self-hosted deployments |

### 2.2 Differentiators

1. **Developer analytics:** typed events, a schema registry, validation, rejected-event diagnostics, environments, playground, CLI and generated types for type-safe tracking.
2. **Privacy by design:** no cookies, no stored IP addresses, data minimization by default, and transparent, published methods.
3. **Honest numbers:** published metric definitions and delivery guarantees.
4. **Deployment choice:** the same product as EU cloud SaaS or self-hosted.
5. **Open source:** an auditable codebase (licence model still to be decided; see section 21).

The developer-analytics differentiator is validated with real developers before and during Phase 3 (section 14).

### 2.3 Out of scope (deliberately)

- Session replay, heatmaps and individual user profiles. These conflict with the privacy model.
- Cross-site tracking and advertising attribution networks.
- Persistent cross-day identification of visitors by default (see section 6.2 for the possible opt-in).
- Native mobile-app analytics SDKs. This may be reconsidered after Phase 8, driven by demand.

---

## 3. Final feature inventory

Each capability has an ID and a target phase. "F" marks a foundation that starts in Phase 1 and is extended later.

### 3.1 Tracking and ingestion

| ID | Capability | Phase |
| --- | --- | --- |
| T1 | Lightweight browser script (< 2 KB gzipped target), pageviews, SPA navigation | 1 |
| T2 | Custom events with typed properties | 1 (protocol and storage), 3 (schema validation) |
| T3 | Automatic outbound-link, file-download and 404 tracking (opt-in) | 2 |
| T4 | Revenue on events (original currency) | 1 (protocol and storage), 2 (reporting) |
| T5 | Server-side tracking with secret API keys | 3 |
| T6 | Public tracking keys, allowed hostnames, one key per environment | 1 (one production environment), 3 (multiple environments) |
| T7 | Bot and spam filtering, abuse limits | 1 (F), 6 (advanced) |
| T8 | First-party proxy setup (script and endpoint on the customer's domain) | 3 |
| T9 | Tracker debug mode with console diagnostics | 3 |
| T10 | Exclusions (paths, IP ranges, own visits) and opt-out mechanism | 4 |
| T11 | Respect Do-Not-Track / Global Privacy Control (site option) | 4 |

### 3.2 Analytics and reporting

| ID | Capability | Phase |
| --- | --- | --- |
| A1 | Pageviews, daily unique visitors, visitors over a range (as defined in section 6), custom event counts | 1 |
| A2 | Traffic trend with date-range picker, custom ranges, site timezone | 1 |
| A3 | Top pages, referrers and sources, countries, devices, browsers, operating systems | 1 |
| A4 | Real-time activity: visitors in the last 5 minutes | 1 (count), 2 (live page) |
| A5 | Sessions: visits, bounce rate, visit duration, views per visit | 2 |
| A6 | Acquisition: channels, UTM campaigns | 2 |
| A7 | Engagement: entry and exit pages, time on page, scroll depth (opt-in) | 2 |
| A8 | Geography: country, region, city | 1 (country), 2 (region and city) |
| A9 | Filters and segments (click-to-filter, combined filters, saved segments) | 2 |
| A10 | Period comparison (previous period, year over year, custom) | 2 |
| A11 | Goals (pageview, event, revenue) and conversion rates | 2 |
| A12 | Funnels | 2 |
| A13 | Revenue reporting (reporting currency, refunds) | 2 |
| A14 | Annotations on charts | 2 |
| A15 | Reports: Overview, Acquisition, Engagement, Conversions | 2 |
| A16 | Metric definitions glossary (in product and docs) | 1 (Phase 1 metrics), 2 (complete) |
| A17 | Custom report builder | 4 |
| A18 | Scheduled email reports | 4 |
| A19 | Shared and public dashboards | 4 |
| A20 | Retention cohorts (within what the privacy model can support) | 8 |

### 3.3 Developer analytics

| ID | Capability | Phase |
| --- | --- | --- |
| D1 | Event Explorer: live stream, filters, payload and enrichment inspection | 3 |
| D2 | Event schema registry (event names, typed properties, required properties, allowed values, versions) | 3 |
| D3 | Validation modes per environment: off, warn, enforce | 3 |
| D4 | Rejected and invalid event diagnostics with reason codes, visible in the Explorer, the tracker debug console and API responses | 1 (reason codes in responses), 3 (diagnostics store and UI) |
| D5 | Environments: production, staging, development (separate keys and data, environment switcher) | 3 |
| D6 | Testing playground: compose and send events, see validation results and generated code | 3 |
| D7 | Secret API keys with scopes, rotation and per-key usage | 3 |
| D8 | JavaScript SDKs: tracker package, React, Next.js, Vue; Node server SDK | 3 |
| D9 | CLI: validate schemas, send test events, generate TypeScript types from schemas | 3 |
| D10 | Data-quality view: rejected, warned and duplicate events per event name and environment | 3 |
| D11 | Personal-data guard: warn or block properties, URL paths and UTM values that look like emails, phone numbers and similar | 3 |
| D12 | Observed-properties catalogue: property names and types seen per event (basis for schema suggestions) | 1 (recorded), 3 (UI and "create schema from observed") |
| D13 | Outgoing webhooks (signed, retried) | 8 |
| D14 | More SDKs: Java, Python, PHP, Go, Ruby | 8 |

### 3.4 Privacy and data management

| ID | Capability | Phase |
| --- | --- | --- |
| P1 | No cookies; no IP addresses stored; daily-rotating salted visitor hash | 1 (F) |
| P2 | Default retention enforced automatically | 1 (F) |
| P3 | Site and account deletion through the deletion lifecycle (section 9) | 1 (F) |
| P4 | Configurable retention per site, applied to existing data | 4 |
| P5 | Granular deletion (environment, date range, event name, property value) | 4 |
| P6 | Full data export (CSV/Parquet, download or S3), scheduled exports | 4 |
| P7 | Data import (Google Analytics 4, CSV, other tools) | 4 |
| P8 | Privacy options: country-only location, disable region/city, exclusions | 4 |
| P9 | Audit log of data and access actions | 1 (deletions), 4 (data actions), 5 (team), 7 (export and streaming) |
| P10 | Documentation for customers' own compliance work (processing description, sub-processors, DPA) | 1 (processing description), 5 (complete) |

### 3.5 Accounts, teams and commercial

| ID | Capability | Phase |
| --- | --- | --- |
| C1 | Sign up, login, email verification, password reset (through the identity provider) | 1 |
| C2 | Organizations with multiple sites | 1 (one organization per user in the UI; multi-organization data model) |
| C3 | Onboarding: create site → install → verify first event | 1 (basic), 5 (guided per framework) |
| C4 | Teams: invitations, roles (owner, admin, editor, viewer), multiple organizations per user, organization switcher | 5 |
| C5 | Account security: MFA, active sessions, social login | 1 (MFA available through the provider), 5 (enforcement options, session management) |
| C6 | Plans, trials, subscriptions, invoices, VAT, dunning | 5 |
| C7 | Usage ledger, quota enforcement (soft and hard limits) | 1 (ledger), 5 (limits and billing) |
| C8 | Notifications: email and in-app (usage, reports, traffic and goal alerts) | 5 |
| C9 | Internal admin console: customer lookup, plan overrides, consented support access with audit, abuse handling | 5 |
| C10 | Marketing website, documentation site, status page, legal pages | 5 |
| C11 | Localization: German first, then more languages | 5 (German), 8 (more) |

### 3.6 Deployment, enterprise and ecosystem

| ID | Capability | Phase |
| --- | --- | --- |
| E1 | Managed EU cloud | 1 (single node) → 6 (high availability) |
| E2 | Supported self-hosted edition: Docker Compose | 7 |
| E3 | Supported self-hosted edition: Kubernetes / Helm | 7 |
| E4 | Enterprise SSO (SAML/OIDC per organization), SCIM | 7 |
| E5 | Custom roles and per-site permissions | 7 |
| E6 | Audit-log export and streaming, IP allow-listing for dashboard access | 7 |
| E7 | Dedicated instances, SLAs, security documentation pack | 7 |
| E8 | Integrations: Slack, Microsoft Teams, Google Search Console, Looker Studio, Zapier/n8n, data-warehouse export | 8 |
| E9 | CMS plugins: WordPress, then others by demand | 8 |
| E10 | Accessibility: checked in every phase; main journeys meet WCAG 2.2 AA before commercial launch | 0–5 (F) |
| E11 | Dark mode | 8 |

---

## 4. Current state and the frontend prototype

### 4.1 What existed at the start

At the start of Phase 0 (this section describes that starting point; the repository has since grown as sections 13 and 19 describe), the `OpenMetrics` repository contained a **frontend prototype**:

- Next.js 16 (App Router), React 19, TypeScript (strict), Tailwind CSS 4, shadcn/ui (Base UI primitives), Recharts 3, d3-geo, pnpm, Node.js 26.
- Pages: Dashboard, Websites, Events, Event Explorer, Goals, Reports (5 tabs), API & SDKs, Billing & Usage, Settings (5 tabs), plus placeholder Docs and Community pages.
- Mock data in `src/lib/app-data.ts`; in-memory React contexts (`SitesProvider`, `EventsProvider`) simulate adding websites and sending test events.
- All user-facing strings in `src/lib/messages.ts`.

There was no backend, persistence, authentication or deployment.

### 4.2 How the prototype is used

- The pages show **which data and actions** the product needs; that feeds the OpenAPI contract.
- The contract is designed on its own merits (naming, pagination, filters, errors) and **is not copied from the mock shapes**. A small mapping layer adapts API responses to component props.
- Mock data is replaced by **OpenAPI-generated fixtures** served through Mock Service Worker (MSW), so the frontend can be developed against the contract before the backend exists.

### 4.3 Metric labels on the dashboard

The prototype's stat cards must match the metric definitions in section 6:

| Prototype card | Phase 1 card | Phase 2 change |
| --- | --- | --- |
| Total Visitors | **Visitors** (sum of daily unique visitors; tooltip links to the glossary) | Unchanged |
| Unique Visitors | **Average daily visitors** | Unchanged |
| Pageviews | Pageviews | Unchanged |
| Conversions | **Custom events** (count) | **Conversions** of all goals together once the site has goals, with a change against the comparison but no sparkline; Visits and Bounce rate added, then Visit duration and Views per visit (no sparkline: the timeseries has neither), in two rows of four |

### 4.4 Page-to-API-to-phase map

| Page | Main API needs | Phase | Gaps to close |
| --- | --- | --- | --- |
| Dashboard | `stats/aggregate`, `stats/timeseries`, `stats/breakdown`, `stats/realtime` | 1 | Card labels (4.3); filter bar and comparisons (Phase 2); loading, empty and error states |
| Websites | `sites` CRUD, installation status | 1 | Per-site settings page (hostnames, timezone, tracking key, retention, delete) |
| Settings → General | `me`, account deletion | 1 | Security section links to the identity provider's account page |
| Settings → Privacy | `sites/{id}/privacy`, `sites/{id}` (`retention_months`) | 1 (read-only defaults), 4 (full) | Per website chosen in the site selector: retention (asks before lowering it), exclusions, own visits and opt-out, location precision, DNT/GPC; read-only for viewers. The website's settings page links to it |
| Settings → Data | `sites/{id}/exports`, `sites/{id}/export-schedules`, `sites/{id}/imports`, `sites/{id}/deletion-requests` | 4 | Per website: exports (create, list with status, download while the link is valid, cancel), scheduled exports, imports (the browser previews the file, uploads it to the presigned link and starts the import; progress and row errors) and data deletions (a summary of the scope, confirmation, state and completion time; no cancel, because the events are hidden within a minute). The lists reload while an export or import runs. Read-only for viewers |
| Settings → Audit log | `organizations/{id}/audit-log` | 4 | Owners and admins: the organization's audit records newest first, filtered by a group of actions and UTC dates, a page at a time; actions in words, with the action code. Viewers are told it is for owners and admins |
| Settings → Sharing and `/share/{token}` | `sites/{id}/shared-links`, `public/shared-dashboards/*` | 4 | Owners and admins of the website chosen in the site selector: create a link with a name, the views it shares, an optional password and an optional expiry; the full link is shown once; list with password, expiry and last view; revoke after confirming. `/share/{token}` is public, not indexed and sends no referrer: the shared views only, a range menu of presets, a password form that keeps a 12-hour grant in a cookie for that page only, and notices for an unknown, revoked or expired link and for too many visits |
| Reports | `stats/*` with filters and dimensions; `reports` CRUD, `stats/reports/{id}` and `stats/report-preview` for Custom; `report-schedules` CRUD for Email reports | 2 (tabs 1–4), 4 (Custom, Email reports) | `?tab=` opens a tab and `?report=` a custom report, as the links in report emails do. Email reports (`components/reports/EmailReports.tsx`) is for owners and admins only. The pages behind the email links, `/emails/confirm` and `/emails/unsubscribe`, are public (`src/proxy.ts`): they read the token from the fragment, take it out of the address bar, and call the backend without a session (`getPublicDataSource`) only when the button is pressed, so mail scanners that open links change nothing |
| Goals | `goals` CRUD, `stats/conversions` | 2 | Conversions over time |
| Funnels | `funnels` CRUD, `stats/funnels/{id}` | 2 | Funnels compared with another period or over time; steps that test event properties (issues.md) |
| Events | `stats` by event name and property | 1 (counts), 3 (full) | Environment switcher |
| Event Explorer | `events` query, `events/stream` (SSE), `diagnostics` | 3 | "Rejected" tab, enrichment details, schema link |
| API & SDKs | `api-keys`, snippets per site and environment | 1 (snippet), 3 (keys) | API key management, CLI docs, playground link |
| Billing & Usage | `usage`, `billing/subscription`, checkout and portal links | 1 (usage display), 5 (billing) | Invoices list, plan comparison |
| Settings → Team | `members`, `invitations`, `roles` | 5 | Invitation acceptance page |
| Settings → Notifications | `notification-settings` | 5 | In-app notification centre |
| Settings → Integrations | `integrations` | 8 | Connector-specific setup flows |

### 4.5 Pages and states the prototype is missing

| Missing | Phase |
| --- | --- |
| Mobile navigation (the sidebar is hidden below 1024 px with no replacement) | 0 |
| Loading skeletons, empty states, error states, 404 page | 0 |
| Login and sign-up (provider-hosted pages, themed) | 1 |
| Onboarding flow and install verification | 1 |
| Per-site settings page, metric glossary | 1 |
| Live page, funnel builder, annotations, saved segments | 2 |
| Event Schemas, Playground, Environments, API keys, data-quality view | 3 |
| Exports, imports, deletion requests with status, public dashboards, audit log | 4 |
| Organization switcher, invitation acceptance, notification centre, admin console | 5 |

---

## 5. Architecture

### 5.1 Target architecture (complete product)

```mermaid
flowchart LR
    subgraph Clients
        TR[Browser tracker]
        SDK[Server SDKs / CLI]
        USR[Dashboard users]
        ADM[Internal staff]
    end

    subgraph Edge
        CDN[CDN: tracker script]
        LB[Load balancer / WAF / TLS]
    end

    subgraph Application
        WEB[web: Next.js + BFF]
        ADMIN[admin: Next.js admin console]
        APP[backend: Spring Boot, role=app]
        ING[backend: Spring Boot, role=ingest]
        WRK[backend: Spring Boot, role=worker]
    end

    subgraph Data
        PG[(PostgreSQL, HA)]
        CH[(ClickHouse, replicated)]
        VK[(Valkey)]
        RP[(Redpanda)]
        S3[(Object storage)]
    end

    subgraph External
        IDP[Identity provider, OIDC]
        STR[Stripe]
        SMTP[Email provider]
    end

    TR --> CDN
    TR -->|/t/v1| LB
    SDK -->|/t/v1, /api/v1| LB
    USR --> LB --> WEB
    ADM -->|restricted network| ADMIN
    LB --> ING
    LB -->|/api/v1| APP
    WEB -->|server-side, user token| APP
    ADMIN -->|internal admin API| APP
    WEB --> IDP
    ING --> RP
    RP --> WRK
    WRK --> CH
    ING --> VK
    APP --> CH
    APP --> PG
    APP --> VK
    WRK --> PG
    WRK --> S3
    WRK --> SMTP
    APP <--> STR
    APP --> IDP
```

In the target state, the backend runs as **one codebase and one image in three roles** (app, ingest, worker), each scaled separately. Redpanda, Valkey and replication are introduced only when their triggers are reached (section 12).

### 5.2 Phase 1 architecture (what is built first)

```mermaid
flowchart LR
    TR[Browser tracker] -->|/t/v1| RPX[Reverse proxy: TLS, no IP logging]
    USR[Dashboard users] --> RPX
    CDNS[CDN: tracker script] -.-> TR
    RPX --> WEB[web: Next.js + BFF]
    RPX -->|/t/v1| BE
    WEB -->|/api/v1, user token| BE
    subgraph BE[backend: one Spring Boot application]
        direction TB
        INGM[ingest module]
        APIM[api modules: identity, organizations, sites, stats, usage, privacy]
    end
    WEB --> IDP[Managed identity provider, OIDC]
    BE --> IDP
    BE --> PG[(PostgreSQL)]
    BE --> CH[(ClickHouse, single node)]
    BK[Backup jobs] --> OS[(Object storage, other location)]
```

**Components operated in Phase 1:** reverse proxy, `web` (Next.js), `backend` (Spring Boot), PostgreSQL, ClickHouse, backups to object storage. The identity provider, error tracking and uptime monitoring are managed services. One or two EU virtual machines, Docker Compose, optionally managed through Coolify. **Zero-downtime deploys** (start the new container, wait for health, switch traffic) are required from Phase 1, because a restart would otherwise reject tracking events.

### 5.3 The backend: one application, extractable ingestion

The backend is a Spring Boot **modular monolith**. Module boundaries are enforced with Spring Modulith tests: modules talk only through their published interfaces (the module overview is generated into `services/backend/docs/modules.md`).

| Module | Responsibility | Phase |
| --- | --- | --- |
| `ingest` | Tracking endpoint (`/t/v1`), protocol validation, abuse controls, enrichment, visitor hashing, event storage, response codes | 1 |
| `identity` | OIDC resource server, user profile mapping, identity-provider admin integration | 1 |
| `organizations` | Organizations, memberships, roles, authorization decisions | 1 |
| `sites` | Sites, hostnames, timezone, tracking keys, environments (Phase 3) | 1 |
| `stats` | Query builder, metric definitions, rollup jobs | 1 |
| `usage` | Usage ledger and reconciliation | 1 |
| `privacy` | Retention enforcement, deletion lifecycle, salts | 1 |
| `audit` | Audit records | 1 |
| `goals`, `funnels`, `annotations`, `segments` | Phase 2 analytics features | 2 |
| `schemas`, `keys`, `diagnostics`, `explorer` | Developer analytics | 3 |
| `jobs` | Job runner: queue, worker, retries ([ADR 021](adr/021-job-runner.md)) | 4 |
| `mail` | Transactional email: templates, delivery through the job runner | 4 |
| `storage` | Object storage: an S3-compatible bucket, download links that expire | 4 |
| `exports` | Data exports of events and sessions as CSV or Parquet | 4 |
| `imports` | Data imports from Google Analytics 4 and CSV files through a staging table | 4 |
| `imports`, `reports`, `sharing` | Data management and reporting | 4 |
| `billing`, `notifications`, `teams`, `admin` | Commercial platform | 5 |
| `enterprise` | SSO connections, SCIM, custom roles | 7 |

**The ingest module is kept extractable:**

- It has its own HTTP path prefix (`/t/v1`), its own concurrency limit and request limits (a bulkhead: requests over the limit are refused at once with `503`, so ingestion cannot take every server thread), its own configuration namespace and its own test suite. When it runs in its own role, it also has its own instances and thread pools.
- It depends on other modules only through two narrow named interfaces: resolving a tracking key to site and environment (cached; `sites :: tracking-keys`) and the current visitor-hashing salt (`privacy :: salts`). Events leave it only through the **event-storage boundary** (`EventWriter`).
- It holds no dashboard state and shares no transactions with other modules.
- The application starts with a **role** setting (`app`, `ingest`, `worker`, or `all` in Phase 1). Each role enables only its modules. Extraction is therefore a deployment change: run the same image twice with different roles and route `/t/v1` to the ingest instances.

**Triggers for running ingest separately** (any one is enough):

1. Ingestion load measurably affects dashboard latency (p95 above budget during traffic peaks).
2. Ingestion needs more instances than the dashboard (or the reverse).
3. Ingestion needs a different availability target or deploy cadence than the rest.
4. A durable log (Redpanda) is introduced, which naturally separates writers from consumers.

The worker role follows the same pattern once background jobs justify it (section 12).

### 5.4 Event ingestion flow (Phase 1)

```mermaid
sequenceDiagram
    participant B as Tracker / SDK
    participant I as ingest module
    participant K as Key cache (from PostgreSQL)
    participant C as ClickHouse

    B->>I: POST /t/v1/events {tracking key, events[]}
    I->>K: Resolve key → site, environment, allowed hostnames
    I->>I: Size and protocol limits, rate limit, bot filter
    I->>I: Enrich: UA, GeoIP (country, region, city), referrer, UTM, local_date
    I->>I: visitor_id = HMAC(salt[site, local_date], ip ‖ ua); IP discarded
    I->>I: Recent event_id check (in-memory, short window)
    I->>C: EventWriter.write(batch) (async insert, wait for flush)
    alt Stored
        I-->>B: 202 Accepted {accepted, rejected[] with reason codes}
    else Storage unavailable
        I-->>B: 503 + Retry-After (nothing accepted)
    else Invalid
        I-->>B: 400/413/422/429 problem details with reason codes
    end
```

Details of the protocol, guarantees and limits are in section 7.

### 5.5 Query path

1. A Server Component in `web` calls the backend with the user's access token. Site, environment, range and filters come from the URL.
2. The backend authorizes the request (organization membership, role, site access) **before** building any query. The `site_id` used in queries comes from the authorization result, never directly from the request.
3. A query builder turns validated metrics, dimensions and filters into parameterized SQL. Only allow-listed names are accepted. Every query has a timeout and resource limits.
4. Closed days are read from rollups; the current day and filtered queries read raw events (section 8.4).
5. Results are cached briefly in process. Cache keys include the site, so deletion can invalidate them.

### 5.6 Identity provider

**Requirements:** standard OIDC for the dashboard; MFA (TOTP and passkeys); social login; email verification and password reset; enterprise SSO per customer organization (SAML and OIDC, Phase 7); SCIM provisioning (Phase 7); a self-hostable option for the self-hosted edition; EU data residency for the cloud.

**Comparison** (based on public information at the time of writing; features, pricing and licences must be re-checked before the decision):

| | Keycloak (self-run) | Zitadel (managed cloud or self-run) | Managed provider (e.g. Auth0, Microsoft Entra External ID, AWS Cognito) |
| --- | --- | --- | --- |
| Operating effort | Highest: we run, upgrade, back up and theme it; Java process with its own database | Low when managed by the vendor; moderate when self-run (Go binary, PostgreSQL) | Lowest |
| Cost | Hosting and our time | Usage-based for managed; hosting for self-run | Usage-based; enterprise SSO connections are often priced separately; costs grow with active users |
| OIDC, MFA, social login | Yes | Yes | Yes |
| Enterprise SSO (SAML/OIDC brokering) | Yes, mature | Yes, configurable per organization | Yes, often on higher tiers |
| Multi-tenant B2B model | Organizations feature in recent versions | Organizations are a core concept | Varies by product |
| SCIM | Not built in at the time of writing; extensions exist (verify) | Supported in recent versions (verify) | Varies by product and tier |
| Self-hosted edition | Yes (Apache-2.0) | Yes (licence changed to AGPL-3.0 in recent versions; acceptable for shipping it unmodified as a separate service, to be confirmed) | No; self-hosters would need their own provider |
| Lock-in risk | Low | Low (same product managed or self-run) | Higher |

**Decision (approved 13 December 2026, issue #1):** managed Zitadel, subject to confirming EU data residency and pricing on the chosen plan before sign-up.

**Recommendation:** use **managed Zitadel** for the cloud in Phase 1. It removes the work of running an identity platform. It offers the multi-tenant and enterprise features needed later and is the same product we can bundle for self-hosters. If verification shows a blocker (for example data residency, pricing or the licence), **Keycloak** is the fallback, self-run or through an EU managed-Keycloak provider. A purely managed proprietary provider is not recommended, because the self-hosted edition would still need a second identity solution.

**Integration rules (independent of the provider):**

- The application uses **standard OIDC**: Auth.js in `web`, Spring Security resource server in the backend (issuer and audience validated).
- PostgreSQL `users` holds the **application profile**: `id`, `idp_issuer`, `idp_subject` (unique together), cached `email` and `display_name` from claims, `locale`, timestamps. There are **no passwords** and no second authentication system.
- **Authorization stays in the application**: memberships and roles live in PostgreSQL, not in identity-provider roles. This keeps permissions portable.
- Provider-specific admin operations (inviting users, configuring an enterprise SSO connection) go through one `IdentityProviderAdmin` interface in the `identity` module, because that is a real responsibility with a provider-specific implementation.
- Local development and integration tests run the chosen provider in a container.

### 5.7 Frontend architecture

- `apps/web` keeps the prototype's structure. `src/lib/data/*` becomes the data access layer: typed functions backed by the generated OpenAPI client, with a small mapping layer to component props. In development and tests the same functions run against MSW fixtures generated from the contract.
- **Server Components first**; Client Components receive data as props and handle interaction.
- **URL state** with `nuqs` for site, environment, range, comparison and filters. This replaces `SitesProvider` and the date-range state. `EventsProvider` is replaced by the real Explorer feed in Phase 3.
- **BFF pattern:** Auth.js keeps the session in an encrypted HTTP-only cookie; route handlers and server actions call the backend on the server. The browser never holds API tokens. CSRF protection on mutations.
- **Errors:** one API client wrapper logs status, endpoint and a body summary on the server and maps problem-details responses to friendly messages; `error.tsx` boundaries per route.
- **Languages (C11):** every route lives under a hidden root segment `app/[lang]`, prerendered for each locale. The proxy picks the locale (the `om_locale` cookie, else the user's `users.locale` copied into that cookie on the first signed-in request, else `Accept-Language`, else English) and rewrites `/x` to `/{locale}/x`, so addresses stay the same in every language. Server code reads the locale from `next/root-params` (`initLocale()` at the top of every page, layout and metadata function, because they render in parallel); client code gets it from `LocaleProvider`. Catalogues live in `src/lib/messages*.ts`; a test makes every locale cover every key with the same placeholders. Saving a language in Settings → General calls `PATCH /api/v1/me` and sets the cookie.
- **Build configuration:** settings that `next.config.ts` reads are build arguments, because Next.js evaluates that file at build time. Everything else, such as `BACKEND_URL` and the sign-in settings, is read at runtime, so one image serves every environment (deploy/README.md, "Images").

---

## 6. Analytics semantics: visitors, sessions and metrics

### 6.1 Visitor identification

`visitor_id = HMAC-SHA256(salt[site_id, local_date], ip ‖ user_agent)`, truncated to 64 bits.

- `local_date` is the calendar date in the **site's timezone** at the moment the event is received. It is stored on every event.
- Each site gets a new random salt for each local date. Salts are stored in PostgreSQL (so all instances and restarts use the same value). A site keeps the salt of its current local date; the previous date's salt is kept only for the midnight carry-over window plus a 15-minute margin (section 6.3), then deleted.
- The IP address and user agent are used in memory only, never stored together with or instead of the hash.

**Known limitations, documented in the glossary:**

| Effect | Direction | Cause |
| --- | --- | --- |
| The same person on two different days counts as two visitors | Over-count across days | Salt changes daily (by design) |
| Several people behind one IP with the same browser version count as one | Under-count | Shared networks (offices, schools, carrier NAT) |
| One person whose IP changes during the day counts as two | Over-count | Mobile networks, VPN switching |
| One person using two browsers or devices counts as two | Over-count | No cross-device identification (by design) |

### 6.2 Privacy, accuracy and identification: the trade-off

| Option | Accuracy over ranges | Privacy impact | Status |
| --- | --- | --- | --- |
| Daily salt, server-side hash (recommended default) | Exact (within the limitations above) per day; no true multi-day uniques | Events can be linked within one day only (and across midnight while a visit goes on, section 6.3); each salt is deleted within about an hour after its day ends | **Phase 1 default** |
| Longer salt window (e.g. 7 or 30 days), opt-in per site | True uniques within the window | Events linkable for longer; the hash is personal data for longer | Possible later site option, **only after legal assessment** |
| Device storage (cookie or localStorage identifier) | Good across days on one device | Storing or reading information on the device may require consent in some jurisdictions | Not planned |
| Probabilistic estimation of multi-day uniques from daily data | Approximate, with an error that is hard to explain to customers | None extra | Not planned; would need research and validation |

### 6.3 Sessions (Phase 2)

- A **session** (shown as a "visit") is a sequence of events with the same `visitor_id` where no gap exceeds **30 minutes**.
- **Midnight boundary:** at local midnight the salt changes, so the same person gets a new `visitor_id`. For the first 30 minutes of a new local day, ingest also computes the hash with the previous day's salt. If that hash had an event in the last 30 minutes (kept in an in-memory map of recently active visitors), the event keeps the previous day's `visitor_id` and session. A visitor who was carried over keeps the previous day's `visitor_id` for as long as the visit goes on (no gap over 30 minutes), also after the window, through an in-memory map from the new day's hash to the old one; so the previous day's salt is not needed after the window and is deleted once the window plus a 15-minute margin have passed (the salt cleanup job runs every 15 minutes).
- **Counting rule:** a session belongs to the local date on which it **started**. A visitor active on both sides of midnight is counted as a visitor on both days, which is correct.
- **Restart limitation:** after a restart close to midnight, the in-memory maps are empty and the sessions of visitors active across midnight split there, as they would without carry-over. The maps hold at most 200,000 visitors each; under more traffic the oldest are dropped, with the same effect. With multiple ingest instances, the map must be shared (Valkey, Phase 6) or traffic must be routed by site. This is documented and measured.
- **Session storage:** sessions are computed from raw events by a scheduled job (and for the current day at query time), not by stateful logic in ingest. Ingest only assigns `visitor_id`; `session_id` is derived.
- **Timezone changes:** a new timezone applies from the change onward. Past events keep their stored `local_date`, so historical daily numbers do not change. The day of the change may be shorter or longer than 24 hours. The settings page warns about this.
- **Daylight-saving transitions:** all timestamps are stored in UTC. Local days of 23 or 25 hours are handled by the timezone database. Hourly charts show the repeated or missing hour explicitly.

### 6.4 Metric definitions

All definitions are for one site and environment over the selected range, using local dates. Events marked as bots are excluded.

| Metric | Definition | Phase |
| --- | --- | --- |
| **Pageviews** | Number of distinct `event_id`s with name `pageview` | 1 |
| **Daily unique visitors** | For one local date: number of distinct `visitor_id`s | 1 |
| **Visitors** (range) | Sum of daily unique visitors over the local dates in the range. Glossary: "A person who visits on three different days counts three times." | 1 |
| **Average daily visitors** | Visitors ÷ number of local dates in the range | 1 |
| **Custom events** | Number of distinct `event_id`s with a name other than `pageview` | 1 |
| **Visitors now** | Distinct `visitor_id`s with an event in the last 5 minutes | 1 |
| **Top pages / referrers / countries / devices / browsers / OS** | Pageviews and visitors (as defined above) grouped by the dimension | 1 |
| **Custom events by name** | Custom events and visitors (as defined above) grouped by event name, without `pageview` | 1 |
| **Channel** | Per pageview, classified at ingest from the URL's UTM parameters and the referrer; the first rule that applies wins: `paid` (`utm_medium` is cpc, ppc, cpm, cpv, cpa, display, banner or starts with paid), `email` (email medium or source, or a webmail referrer), `social` (social medium, or a known social network as referrer or source), `organic_search` (`utm_medium` organic, or a known search engine as referrer), `referral` (any other external referrer or `utm_source`), `direct` (no referrer, or one of the site's own hostnames). The lists are in `ingest/Channels.java` | 2 |
| **Acquisition breakdowns** | Pageviews and visitors (as defined above) grouped by channel, source, `utm_medium`, `utm_campaign`, `utm_term` or `utm_content`; with `count=visits`, the visits grouped by their first event's value, read like the totals' visits (`sessions` for built start dates, the raw events for the others) | 2 |
| **Visits** | Number of sessions started in the range | 2 |
| **Bounce rate** | Share of visits with exactly one pageview and no engagement event. An engagement event is any event other than a pageview (custom events, and the tracker opt-ins such as outbound clicks, downloads and scroll depth), so a visit bounces when its only event is one pageview. A visit without a pageview is not a bounce. Rounded to three decimal places, for example 0.429 (42.9 %) | 2 |
| **Visit duration** | Average of (last event time − first event time) over visits with more than one event, rounded to the second; single-event visits are excluded from the average and the rule is stated | 2 |
| **Views per visit** | Pageviews in visits ÷ visits, to two decimal places | 2 |
| **Entry / exit page** | First / last pageview of a visit; per page, the visits that started in the range with it as their entry / exit page | 2 |
| **Time on page** | Average of (next pageview time − pageview time) within the same visit, over the pageviews that have a next pageview, rounded to the second; the last pageview of a visit is excluded and the rule is stated | 2 |
| **Scroll depth** | Per page, the average over the visits that viewed it of the deepest `depth` of their `scroll_depth` events on it (0 without one), in whole percent; null when no visit has one (scroll depth not tracked) | 5 |
| **Location breakdowns** | Pageviews and visitors (as defined above) grouped by country, region or city, looked up from the IP address at ingest (`ingest/Locations.java`), as precisely as the site's location precision allows. A region is shown as `region, CC` and a city as `city, region, CC` (or `city, CC` without a region), so that places of the same name stay apart; region and city need a city-level GeoIP database, and are unknown without a country. Approximate (docs/privacy page) | 2 |
| **Filters** | Allow-listed `dimension operator value` triples (`is`, `is_not`, `contains`, `does_not_contain`; at most 5, combined with AND; values bound as parameters, `stats/Filters.java`). Event metrics and breakdowns count the matching events; visit metrics and pages the visits with a matching event. Filtered queries read raw events, never rollups; visitors now is not filtered. Saved segments (`saved_segments`, Segments API, `stats/Segments.java`) store 1 to 5 filters under a name per site, at most 50; every member saves them, viewers delete only their own | 2 |
| **Custom reports** | Saved report definitions per site (`report_definitions`, Reports API, `stats/Reports.java`, at most 100): a type (`totals`, `timeseries` or `breakdown`), metrics, a dimension or an interval, filters, a range rule (a preset or fixed dates), an environment and a chart, each checked against the allow-list of the type (`stats/ReportDefinitions.java`). Reports → Custom builds them with a live preview (`components/reports/CustomReports.tsx`, `stats/report-preview`, 400 ms after the last change) and lists the saved ones. `stats/reports/{id}` and `stats/report-preview` run a definition through the same `StatsController` methods, cache and query limits as `stats/aggregate`, `stats/timeseries` and the first page of `stats/breakdown`, so a report's numbers are those operations' numbers (golden tests in `ReportsIntegrationTests`). Every member saves reports; members change and delete their own, admins and owners any | 4 |
| **Scheduled email reports** | A standard report (a tab of Reports) or a custom report sent by email after every past day, week (Monday to Sunday) or calendar month at 06:00 in the site's timezone (`report_schedules`, `report_schedule_recipients`, `sites/{id}/report-schedules`, `stats/ReportSchedules.java`, at most 20 per site, 10 recipients each). The worker (`stats/ReportScheduling.java`) sends each period once: it stores the last period sent, so a repeated or late run only moves on, and computes the next run in local time, so daylight-saving changes move it with the clock. The email holds the totals with their change on the previous period, the top 10 values of the report's dimension, or the goals' conversions (`stats/ReportDigest.java`, from the same repository queries as the Stats API), a link to the report and an unsubscribe link. Members of the organization get the emails while they are members; other addresses first confirm with a link valid for 14 days (only its hash is stored). The links open the web app (`openmetrics.reports.app-url`), which calls the public operations `public/report-emails/confirm` and `unsubscribe`: API paths without sign-in, authorized by the token, which travels in the URL fragment so it stays out of server logs. Owners and admins schedule | 4 |
| **Shared dashboards** | A read-only link to one site's dashboard for people without an account (A19, section 10.2; `shared_links`, `sites/{id}/shared-links`, `stats/SharedLinks.java`, at most 50 per site). The owner or an admin chooses the views (traffic, sources, pages, locations, devices, goals), an optional password and an optional expiry. Only the SHA-256 hash of the 32-byte token is stored, and the password as a PBKDF2 hash; revoking deletes the row, so a revoked or expired link is refused at once. The public operations `public/shared-dashboards/describe` and `view` take the token in the body and read only the link's views of its site's production environment, through the Stats API's methods and cache (`StatsController.shared`). A correct password answers with a 12-hour grant (an HMAC keyed with the password hash), so the password is sent once. Reads and password checks are limited per link (`SharedLinkRateLimiter`) | 4 |
| **Conversions** | Visits (or visitors, chosen per goal) that completed the goal: with a pageview whose pathname matches the goal's `path` (`*` for any characters, compared with `LIKE`), or a custom event of the goal's name (a revenue goal: one with revenue). Goals are in `goals` (Goals API, `stats/Goals.java`, at most 20 per site); `stats/conversions` adds each goal's condition to the filters, so it reads raw events and counts visits like a filtered query: one query for all goals counted by visits (a flag per goal on each event) and one for all goals counted by visitors (`uniqExactIf` per goal), with the range's visits and visitors as the totals. A revenue goal also gets its gross revenue: the `stats/revenue` query with the goal's condition as a filter, one per revenue goal (and per range with a comparison) | 2 |
| **Conversion rate** | Conversions ÷ visits (or visitors) | 2 |
| **Revenue** | Section 8.5 | 2 |

The glossary is shown in the product (tooltips) and in the documentation. **Every metric has a golden-dataset test** (section 16).

---

## 7. Event protocol, ingestion and delivery guarantees

### 7.1 Tracking protocol v1

The protocol is defined in `contracts/tracking-protocol.schema.json` (JSON Schema, with valid and invalid example payloads in `contracts/examples/tracking/`) and versioned through the path (`/t/v1`). It is designed in Phase 0 so that Phase 3 (schemas, validation, environments, server-side tracking) needs no breaking change.

```json
{
  "events": [
    {
      "event_id": "0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e",
      "name": "purchase",
      "url": "https://shop.example.com/checkout/done",
      "referrer": "https://www.example.org/",
      "timestamp": "2026-12-11T10:15:30.123Z",
      "schema_version": 3,
      "revenue": { "amount": "49.99", "currency": "EUR" },
      "properties": {
        "plan": "premium",
        "is_trial": false,
        "items": 3,
        "cart": { "coupon": "WINTER", "value": 59.99 },
        "tags": ["gift", "express"]
      }
    }
  ]
}
```

| Field | Rule |
| --- | --- |
| Credential | Browser: public tracking key in the `key` query parameter or the `X-OM-Key` header. Server: secret API key in `Authorization: Bearer` with `events:write` (Phase 3), together with the site's tracking key, which chooses the site and environment and must belong to the key's organization. |
| `event_id` | UUIDv7 generated by the tracker or SDK, reused on every retry. Required in v1 (the server generates one only for legacy clients and marks it). |
| `name` | 1–120 characters, `[A-Za-z0-9_.:-]`. `pageview` is reserved. |
| `environment` | **Not sent by the client.** It is derived from the key, because each environment has its own key. This prevents a production key from writing staging data. Phase 1 sites have one environment, `production`; from Phase 3 an owner or admin adds others (`createEnvironment`, at most 10 per site), each with its own key, and the stats endpoints read one environment at a time (`environment`, `production` if omitted). |
| `timestamp` | **Browser:** ignored; the server receive time is used, because client clocks are unreliable. **Server SDKs:** optional; accepted if between 7 days before and 5 minutes after receive time, otherwise rejected. Both event time and `received_at` are stored. |
| `schema_version` | Optional integer. Stored in Phase 1, validated against the registry from Phase 3. |
| `revenue` | Optional. `amount` as a decimal string (or number) with up to 4 decimal places; `currency` as ISO 4217. Phase 1 stores it; Phase 2 reports it. |
| Server-side context | Server SDKs may pass the end user's `ip` and `user_agent` in a `context` object so the server event gets the same daily `visitor_id` as browser events. They are processed like browser IPs and never stored. |

### 7.2 Typed properties and limits

**Allowed property values:** string, integer, decimal number, boolean, null, arrays of scalars, and objects. Objects are flattened to dotted paths (`cart.coupon`, `cart.value`).

| Limit (proposed defaults, to be validated with real usage) | Value | On violation |
| --- | --- | --- |
| Request body | 32 KB per browser request; 512 KB per server batch; at most 100 events per request | Reject request (`413`: `payload_too_large`, `batch_too_large`) |
| Properties per event (after flattening) | 50 | Reject event (`property_limit_exceeded`) |
| Nesting depth | 3 levels | Reject event (`nesting_too_deep`) |
| Property name | 1–64 characters, `[A-Za-z_][A-Za-z0-9_]*` per path segment | Reject event (`invalid_property_name`) |
| String value | 1,024 characters | Truncate and mark the event `warned` (`value_truncated`) |
| Array length | 50 items, scalars of one type | Reject event (`invalid_array`) |
| Distinct event names per site | 500 | New names rejected (`event_name_limit`) and reported |
| Distinct property paths per site | 2,000 | New paths rejected (`property_limit_site`) and reported |
| Integers | Signed 64-bit range | Reject event (`number_out_of_range`) |

**Accepted / rejected semantics:** every event in a request is either **accepted** (stored, `validation_status` = `unvalidated`, `valid` or `warned`) or **rejected** (not stored, reason code returned). A batch can be partially accepted. The response lists rejected events by index with reason codes, using the same codes as the API errors and the Phase 3 diagnostics. If every event is rejected, the response is `422` (`events_rejected`) with the same list. The codes and response shapes are defined in `contracts/reason-codes.yaml` and `contracts/reason-codes.md`. Phase 3 adds schema validation with the modes off, warn and enforce, using the same mechanism.

The **observed-properties catalogue** records which property paths and types were seen per event name. It is cheap to maintain and lets Phase 3 offer "create a schema from what you already send".

### 7.3 What "accepted" means

| Phase | Acceptance means | Protected against | Not protected against |
| --- | --- | --- | --- |
| 1–5 | The event passed validation and ClickHouse confirmed the insert (asynchronous insert with `wait_for_async_insert=1`, so the response waits until the buffered batch is written to a table part) | Backend restarts after acknowledgement; client retries (with the deduplication below) | Loss of the ClickHouse disk or host since the last backup; OS-level loss of very recent writes on power failure (enabling the MergeTree `fsync_after_insert` setting will be evaluated against its cost) |
| 6 (with Redpanda) | The event is written to a replicated log (`acks=all`) | Single-node failure of ClickHouse or of a broker; ClickHouse outages (ingest keeps accepting) | Loss of the whole cluster or region beyond backups |
| 6 (with ClickHouse replication, without Redpanda) | Insert confirmed on a quorum of replicas (`insert_quorum`) | Single replica failure | Cluster-wide outage (ingest returns `503`) |

Events a site excludes by path or IP range (feature T10, Phase 4) are acknowledged in `accepted` like stored events, so that clients do not resend them, but they are dropped before storage and only counted (`ingest_daily_counts.excluded_events`); they are never metered or billed.

Phase 1's backup schedule defines the remaining risk: nightly backups give a **recovery point of up to 24 hours** for a disk or host loss. More frequent incremental backups will be evaluated against their cost. This is stated in the documentation and in the SLA once there is one.

**When ClickHouse is unavailable** (Phase 1–5), ingest returns `503 Service Unavailable` with `Retry-After` and accepts nothing. It does not buffer in memory, because a buffered event acknowledged with `202` could be lost on restart, which would break the definition above.

**Deploys:** zero-downtime deploys keep ingestion available during releases.

### 7.4 Duplicates and idempotency

- **Event-level identity:** every event has an `event_id` that is reused on retries.
- **Ingest check:** ingest keeps the `event_id`s accepted in the last 15 minutes in memory. A retry of an already accepted event is acknowledged as accepted without being stored again. This catches the common retry case on a single instance. It does not catch every case: two concurrent copies, retries after a restart, or retries routed to another instance.
- **ClickHouse insert deduplication** works per inserted block and depends on the table engine and settings. It is **not** event-level deduplication and is not relied on for correctness.
- **Counting:** metrics count distinct `event_id`s (section 6.4). Rollups for closed days are built by a job that removes duplicates by `event_id`. Queries on raw data use distinct counting where its cost is acceptable. A daily job measures the remaining duplicate rate per site and reports it in the data-quality view, with an alert threshold.
- **No exactly-once claim:** delivery is at-least-once (server SDKs) or best-effort (browser); counting is deduplicated by `event_id` as described.

### 7.5 Browser delivery (best-effort)

- During the page's lifetime, the tracker sends events with `fetch(..., { keepalive: true })`. It can read the response. On network errors, `503` or `429`, it retries **up to 3 times** with backoff and the same `event_id`, as long as the page stays open. On `4xx` validation errors it does not retry (debug mode prints the reason).
- When the page is being hidden or closed (`visibilitychange` / `pagehide`), the tracker uses `navigator.sendBeacon()`. **`sendBeacon` does not expose the HTTP response to JavaScript**, so these sends cannot be retried and their outcome is unknown.
- The tracker keeps **no persistent queue** (no localStorage), in line with the no-device-storage design.
- Events can also be lost to ad blockers, network failures, closed tabs and browsers that cancel requests. Browser delivery is therefore documented as **best-effort**. The first-party proxy setup (T8) reduces losses from blocklists.

### 7.6 Server-side delivery (at-least-once, Phase 3)

- SDKs send batches with an `event_id` per event. They retry on network errors, `5xx` and `429` with exponential backoff and jitter, honouring `Retry-After`. They never retry on `400`, `413` or `422`.
- SDKs hold a bounded in-memory buffer and flush on shutdown. When the buffer is full they drop the oldest events and report this through a callback and a metric. An optional disk spool can be added later if customers need it.
- Delivery is **at-least-once while the SDK process is running**. Duplicates are handled as described in 7.4.

### 7.7 Abuse controls and spoofed traffic

A browser tracking key is public. Anyone can copy it and send events with it, so **ingestion cannot be authenticated for browsers**. The controls reduce and expose abuse; they do not prevent a determined attacker from sending fake events:

- **Origin/Referer and `url` hostname** must match the site's allowed hostnames. This stops casual misuse from other websites, but scripts can forge these headers.
- **Rate limits** per key and per client IP, held in memory, with IPs held only as a keyed hash using a per-process secret.
- **Bot filtering:** user-agent lists, headless-browser signals, and events without a plausible browser context.
- **Plan quotas:** a hard ceiling per site and day prevents unlimited injection from causing unlimited cost.
- **Exclusions (Phase 4, #339):** `getSitePrivacy` and `updateSitePrivacy` (`/api/v1/sites/{id}/privacy`, admin) keep up to 50 excluded path patterns (`*` within a segment, `**` across segments, a trailing `/**` also matching the bare path) and 50 IP ranges (stored in canonical CIDR notation) per site in `sites.excluded_paths` and `sites.excluded_ip_ranges`. Ingest reads them with the tracking key (`ResolvedTrackingKey.exclusions`, cached for the key cache's minute) and drops a valid event whose path or client address matches before the schema and personal-data checks, so its payload never reaches storage or diagnostics. Browser events are matched by the client address (or the address a first-party proxy forwards), server events by `context.ip`. The address is only compared in memory; the audit log records only how many entries there are.
- **Own visits and opt-out (Phase 4, #339):** the tracker sends nothing while the browser's local storage holds a non-empty `openmetrics_ignore`, checked before every send. It never writes the key: the owner sets it in the browser console (Settings → Privacy shows the line) and a site sets it from an opt-out button. A link that sets it (`?openmetrics=exclude`) would not fit the 2 KB budget.
- **Do-Not-Track and Global Privacy Control (Phase 4, #340, T11):** `sites.respect_dnt` (off by default), part of `SitePrivacy`. When on, ingest drops every valid event of a request with `DNT: 1` or `Sec-GPC: 1` like an excluded one (acknowledged, counted in `excluded_events`, never stored), for browser and server requests alike, and the site's snippet carries `data-dnt`, with which the tracker checks `navigator.doNotTrack == "1"` and `navigator.globalPrivacyControl` next to `openmetrics_ignore` and sends nothing. The audit log records `site.respect_dnt_changed`.
- **Location precision (Phase 4, #341, P8):** `sites.location_precision` (`city`, the default; `region`; `country`), part of `SitePrivacy`. Ingest reads it with the tracking key and empties the finer fields before storage (`Locations.Location.at`), for browser and server events. Stored events keep what they have, so a breakdown by `region` or `city` that the site no longer collects carries `not_collected: true` (`ReadableSite.locationPrecision`), and Reports → Locations hides those tabs and says why. The audit log records `site.location_precision_changed`.
- **Visibility and repair:** traffic spikes are flagged, and customers can delete a time range of data (Phase 4, see
  section 9.2 and the traffic spike flags under feature D10).
- Server-side ingestion uses **secret keys** (Phase 3), which are real authentication.

---

## 8. Data model

### 8.1 PostgreSQL

| Phase | Tables added |
| --- | --- |
| 1 | `users` (profile mapped to `idp_issuer` + `idp_subject`), `organizations`, `memberships` (owner, admin, viewer), `sites` (timezone, status), `site_hostnames`, `environments` (one `production` row per site), `tracking_keys`, `daily_salts`, `usage_daily`, `deletion_requests`, `deletion_tasks`, `audit_log`, `observed_properties` |
| 2 | `goals`, `funnels`, `funnel_steps`, `annotations`, `saved_segments`, site `reporting_currency` |
| 3 | `event_definitions`, `event_property_definitions`, `api_keys` (hashed, scoped), additional environments |
| 5 | `memberships.role` also `editor` (V41); `invitations` (V42, only the token's SHA-256); `organizations.require_mfa` (V43); `plans`, `entitlements`, `subscriptions` (V44); `usage_periods` (V45, closed periods immutable); `organization_quotas` (V46); `billing_customers`, `billing_subscriptions`, `stripe_events` (V47, Stripe ids only); `notifications`, `notification_settings`, `alert_rules` (V48); `admin_audit`, `plan_overrides`, `abuse_flags` (V49, staff identities by subject and email, no foreign key from the audit); `support_grants`, `suspensions` (V50, at most seven days of access; one suspension in force per scope) |

**Roles (Phase 5, #383, C4).** A member is an `owner`, `admin`, `editor` or `viewer`, from the most to the least access. `OrganizationRole` holds every decision as an exhaustive `switch`, so a new role cannot be added without deciding what it may do: every role reads the organization's sites, settings and statistics (`canReadSite`); editors and above change the analysis, which is goals, funnels and report schedules and the reports, segments and annotations other members saved (`canEditAnalysis`, through `SiteAccess.editable`); admins and above change sites, their settings, hostnames, environments, tracking keys, event schemas, API keys and shared links, read the audit log and export, import and delete data (`canManageSite`, `canReadAuditLog`); admins and above manage members and invitations (`canManageMembers`); owners also delete sites (`canManageOrganization`). Every member changes what they saved themselves. The contract names each operation's lowest role in `x-required-role` and, where another member's item needs more, `x-others-role`. `RoleMatrixIntegrationTests` lists every operation with its expected access, fails for an operation without an entry or one that disagrees with the contract, and sends each operation as a member of every role: lower roles must get `403 forbidden` and change nothing, the others the owner's answer. The web app reads the caller's role from `listOrganizations` (`lib/roles.ts`) and hides or disables what it cannot do; unknown roles count as viewers.

**Teams (Phase 5, #384).** The `teams` module (contract tag *Team*) lists the members of an organization to every member and lets owners and admins change roles, remove members and invite people by email; any member can leave. Only owners make, change or remove owners, the role given or invited is at most the caller's own (`OrganizationRole.includes`), and the last owner can be neither demoted, removed nor leave (`409 conflict`); these checks run with the organization row locked. An invitation is valid for 7 days and is sent as a link to `/invitations/accept#token=…` in the web app: the token is 32 random bytes in the URL fragment, so it reaches neither logs nor referrers, and only its SHA-256 is stored, unique among open invitations. Resending replaces the token and the 7 days, revoking ends it; there are at most 50 open invitations per organization and one per address. Accepting needs a signed-in user whose verified email is the invited address and who is not yet a member, and adds the membership in the same transaction. Ended invitations are deleted after 30 days by the worker (`InvitationCleanup`). With a Zitadel service user's token (`openmetrics.identity.admin`, `IdentityProviderAdmin`), an address without an account gets one and Zitadel emails how to set it up; without it invitees sign up themselves. The audit log records `member.invited`, `.invitation_resent`, `.invitation_revoked`, `.joined`, `.role_changed`, `.removed` and `.left`, without email addresses. In the web app (#385), Settings → Team lists the members to everyone and, for owners and admins, the open invitations with an invite form; `/invitations/accept` needs a signed-in user, and the sign-in page keeps the link's token in the tab's session storage while its owner signs in or signs up.

**Several organizations (Phase 5, #386, C4).** A user belongs to their personal organization, the ones they create (`createOrganization`, at most 20 owned, audited as `organization.created` by the Teams module because Audit depends on Organizations) and the ones they join by invitation; `listOrganizations` lists them all with the user's role. The web app keeps the chosen one in the HTTP-only cookie `om_organization` (`lib/organization-cookie.ts`), which `getCurrentOrganization` reads on every request; every page, the site picker, Settings and the server actions go through it, so they all show the same organization, and an unknown or stale value falls back to the first organization by name. The backend checks membership on every request in any case. The switcher sits in the top bar from `lg` and in the mobile menu below; switching opens the dashboard, because the selected site and filters belong to the previous organization. Accepting an invitation selects the organization joined, and leaving one clears the choice. Account deletion already handles several organizations: it is refused while the user is the only owner of any organization with other members, and deletes the sites of every organization the user is the only member of.

**Account security (Phase 5, #387, C5).** An owner can require two-factor authentication for an organization (`organizations.require_mfa`, `updateOrganization`). `Authorization`, which every organization and site operation goes through, then asks the Identity module's `SecondFactors` whether the member has a second factor at the identity provider (cached briefly) and answers `403 mfa_required` if not; reading the organization and leaving it stay possible, and API keys are not affected. The web app sends `mfa_required` to `/mfa-required`. Users list and end their sessions at the identity provider (`/api/v1/me/sessions`); because ending a Zitadel session does not revoke the JWTs issued for it, the web app's proxy checks the session at the provider's userinfo endpoint once a minute, so an ended session signs that browser out within a minute. Both need the identity provider admin token; docs/identity.md describes the details and what happens without it. The setting and ended sessions are audited by the Teams module, for the same reason as `organization.created`.

**Plans and usage periods (Phase 5, #388, C6, C7).** The `plans` module holds plans, their `entitlements` (a feature with a quantity, null for no limit; a feature without a row is not included) and each organization's `subscriptions` by UTC day. A database trigger gives every new organization the default plan, so the Plans module needs nothing from Organizations; existing organizations were put on `early_access`, which keeps the limits that applied before plans (500 members, 50 API keys, 50 shared links per site) and has no event allowance. `Entitlements` is the one place that answers which plan is in force, whether a feature is included and how much of it: team members (counted with open invitations when inviting), API keys, shared links per site and requiring two-factor authentication go through it, never above the contract's list limits, and `PlanChecksTests` fails if code outside the module reads the plan tables or names a plan. After metering, the usage job sums each billing period (a calendar month in UTC until Stripe sets the periods, #390) from `usage_daily` into `usage_periods`: billable events only, `production` apart from the other environments (the recommended answer to decision 8, which #382 still has to confirm), each plan in force counting for its share of the days. A period is closed once its last day is metered and never changes afterwards; a later adjustment to one of its days is billed as a credit (#390). `getUsage` returns the current period with its allowances and a linear forecast, and Billing & Usage shows them.

**Quotas (Phase 5, #389, C7).** After the usage periods, the usage job checks each organization's production and non-production events against the period's allowance (`Quotas`) and keeps one state per scope in `organization_quotas`: `normal`, `soft` from `openmetrics.usage.quota.soft-share` (80%), `grace` once the allowance is reached (events are still accepted for `grace-period`, 7 days), and `hard` after the grace period if the organization is still above it. Each step up emails the owners once, and the web app shows a banner from `getQuota`. Hard is reachable only through grace, so no event is refused before the owners were told. The ingest role asks `QuotaLookup` (the usage module's `quotas` named interface; a 30-second cache per organization and scope) before reading a request body and answers `429 quota_exceeded` with `Retry-After` until the period ends; a new period or a plan with a larger allowance lifts the state at the next check. The share and the grace period are placeholders until #382 decides the limit policy.

**Billing (Phase 5, #390, C6).** The `billing` module bills through Stripe's API (called with Spring's `RestClient`, API version pinned; no SDK). An owner opens Stripe Checkout for a plan (`openmetrics.billing.prices` maps plan ids to Stripe prices, so the module never names a plan): Stripe collects the payment method, the billing address, the tax ID and VAT (Stripe Tax), and the first subscription of an organization starts with a trial. Plan changes, payment details, invoices and cancellation at the end of the period are in Stripe's customer portal, with Stripe's proration. Stripe's webhook (`/api/v1/public/billing/stripe-events`, authorized by its HMAC signature, at most 5 minutes old) records each event id and handles it in the same transaction, so a replay changes nothing and a failure is retried by Stripe; subscription, checkout and invoice events fetch the subscription from Stripe, so the order of events does not matter. While the subscription is `trialing`, `active` or `past_due` (Stripe retrying a payment) the organization is on its price's plan; once it is `canceled`, `unpaid`, `incomplete_expired` or `paused`, on the default plan. The plans module's `Subscriptions` makes each change from today and publishes `PlanChanged`, on which the usage module evaluates the quotas at once. The owners are emailed on the first failed payment of an invoice and when the subscription ends. Billing periods for usage stay calendar months in UTC (prices are flat; usage is not billed by Stripe yet). Billing & Usage (#391) compares the plans by their entitlements, shows the period's limit state, and lists the owners the invoices from Stripe, linking only to Stripe's pages.

**Notifications (Phase 5, #392, C8).** The `notifications` module (app and worker roles) is how other modules tell people something: a module describes a `Notice` (kind, organization, title, text, a path in the web app and a dedupe key that identifies the cause) and `Notifications` sends it to the organization's owners, all its members, given users or the user with an address. Each recipient gets a cause once (`notifications` is unique per user and dedupe key, and the row is written also when the recipient gets the kind by email only), by the channels they chose for the kind in `notification_settings` (both by default). The usage limits' hard step and the billing kinds are required: always by email and in the app. `team_invited` is in the app only, since the invitation email is always sent. Emails use the notice's template or the generic `notification` template, with a link to the settings. The quota emails, the billing emails (and the new `billing-trial-ending`, from Stripe's `customer.subscription.trial_will_end`) and the team's role changes and invitations go through it. The notification centre (`listNotifications`, the 50 newest and the unread count; `markNotificationsRead`) and the settings (`getNotificationSettings`, `updateNotificationSettings`) are the user's own; the worker deletes notifications after `openmetrics.notifications.retention` (90 days). Alert rules belong to the stats module (`listAlertRules`, viewer; `createAlertRule` and `deleteAlertRule`, editor; at most 20 a site): `AlertChecks` checks each rule once a day from 06:00 in the site's timezone on the day before, production only. A traffic rule compares the day's visitors or pageviews with the daily mean of the seven days before and fires at the threshold in percent above (spike) or below (drop); a mean under 10 is not compared. A goal rule fires when the goal had fewer conversions than its threshold. A rule that fires notifies every member, once per rule and day. In the web app (#393) the bell in the top bar is the notification centre: it refreshes every minute while the tab is visible, marks a notification read when it is opened and switches to the notification's organization before following its link. Settings → Notifications sets the channels per kind and the current website's alert rules.

**Admin API and console (Phase 5, #394, C9).** The `admin` module serves the Admin API (`contracts/admin-openapi.yaml`, `/internal/admin/v1`) on its own port (`openmetrics.admin.port`, 8090) through a second Tomcat connector: on the public port every path under `/internal/` answers `404`, and on the admin port everything else does except the health endpoints. The public reverse proxy never routes it. Staff sign in with a separate OIDC client of the staff identity provider (`openmetrics.admin.identity`: issuer, the staff project's audience, the roles claim); a token also needs a second factor in its `amr` claim (`403 mfa_required`) and a staff role, `support` (lookup, abuse flags) or `admin` (also overrides, resolving flags and the admin audit). Every call, also a refused one, is a row in `admin_audit` (staff member, method, path, status, action, target, reason); the row is written before the call runs, and a call that cannot be recorded is refused with `503`. Writes require a reason. The lookup shows account metadata only (members, sites with hostnames, the plan in force with its allowances, the event limit state, overrides and flags); analytics data needs the customer's consent. Overrides are a plan, or one feature's allowance, from today until a day at most 366 days ahead (`plan_overrides`); the plans module's `PlanOverrides` gives and revokes them and `Entitlements` applies them on top of the subscription, day by day, so quotas, feature gates and billing periods all see them. Abuse flags change nothing by themselves. The worker deletes audit rows after `openmetrics.admin.audit-retention` (400 days). `apps/admin` is a small Next.js app for staff on a private host, never the customer domain: search, an organization's page with the override and flag forms (admin-only controls hidden for support) and the audit list; its eight-hour session holds the staff access token on the server only (docs/admin.md).

**Consented support access and suspensions (Phase 5, #395, C9).** The `support` module (app role) holds both. Owners grant staff read-only access to one site or every site for 1 to 168 hours (`support_grants`, Settings → General) and revoke it; owners and admins see each grant with how often and when staff looked. The Admin API's `getSupportOverview` answers only while a grant in force covers the site (`403 support_access_required`); it records the view before reading anything, in `admin_audit` and as a staff record (`support_access.viewed`, the staff member as a name-based UUID of their subject) in the organization's `audit_log`, then reads the production totals and top 10 rows of five breakdowns through the Stats API's queries and cache (`stats` module, `SupportStats`). Admins suspend the event collection of a site or of an organization (`suspensions`, at most one in force per scope) with an internal reason and a notice; the owners get a required `suspension` notification by email and in the app, and the change is a staff record in the audit log. The tracking-key lookup marks the keys of suspended sites, so ingest answers `403 ingest_suspended` within the key cache's lifetime (a minute) without a new dependency. Members still sign in, read, export and delete their data while suspended.

**Website and status page (Phase 5, #398, C10).** A public website (`apps/website`: home, features, pricing, status and the legal pages) was built with #398 and removed on 29 December 2026 by the owner's decision; a new one follows once the application is finished ([issues.md](../issues.md), entry 101). What stays for it: `listPublicPlans` (`GET /api/v1/public/plans`, open to anyone): the plan new organizations get, then the plans checkout offers when Stripe billing is on, with their entitlements; and the web app's `WEBSITE_URL`, which the legal links of the terms acceptance point to.

**Event schemas (Phase 3).** A schema declares one event name of a site: a description and up to 50 typed properties (`string`, `integer`, `decimal`, `boolean` and their arrays), each optionally required and restricted to up to 100 allowed values. Every change through `updateEventSchema` stores a new **version** (at most 1,000 per event); earlier versions stay readable, and deleting a schema removes all its versions. A site has at most 500 schemas. Each version is one `event_definitions` row with its `event_property_definitions`; changes to a site's schemas are serialised with an advisory lock so that version numbers and the schema limit hold under concurrent requests. 
**Schema validation in ingest (Phase 3).** Each environment has a validation mode (`environments.validation_mode`, set with `updateEnvironment`, `off` by default). In `off` nothing is checked. In `warn` an event that breaks its schema is stored with `validation_status` `warned` and the warning `schema_warning`. In `enforce` it is rejected with `schema_violation`, and an event whose name has no schema with `unknown_event`. Pageviews are never checked. An event is checked against the version in its `schema_version`, or the latest version; a version that does not exist breaks the schema. The check covers required properties (`null` counts as missing), the declared type (an integer is also a decimal; an empty array matches every array type) and the allowed values (numbers compared by value, so `2` equals `2.0`). Undeclared properties are allowed. An event that matches its schema is stored as `valid`. Only the first broken property, by path, is reported. Ingest reads schemas through the `schemas :: lookup` named interface and caches them, like tracking keys and their modes, for `openmetrics.ingest.key-cache-ttl` (one minute), so changes apply within that time.

**Secret API keys (Phase 3, D7).** The `keys` module stores an organization's keys in PostgreSQL `api_keys`: a name, the scopes (`events:write`, `stats:read`, `schemas:read`), the SHA-256 hash of the secret and its first 14 characters, which identify it in lists. The secret (`om_sk_` and 40 letters and digits) is generated on the server and returned only in the response that creates or rotates the key, with `Cache-Control: no-store`; the `Idempotency-Key` header is ignored for those two writes, because a replay would need the secret stored. A rotation keeps the previous hash working for a grace period (default 24 hours, 0 to 168); revoking refuses both secrets at once. `ApiKeyAuthenticator` is the module's interface for the endpoints that accept keys (#116, #117): it checks the format, looks the hash up on every request (nothing is cached, so a revocation takes effect with the next request), counts the request against the key's rate limit (600 per minute, per process), checks the scope and records the last use to the minute. Every member can list the keys; owners and admins create, rotate and revoke them, recorded in the audit log without the secret. An organization has at most 50 keys.

**Server-side tracking (Phase 3, T5).** `/t/v1/events` accepts server requests that send a secret API key with `events:write` in `Authorization: Bearer` and the site's tracking key as browsers do; the tracking key chooses the site and environment, and both must belong to the same organization (`401 invalid_key` otherwise). Server requests skip the `Origin` and hostname checks and the per-client and per-tracking-key limits; the API key's own limit applies instead (600 per minute, `429` with `RateLimit-*` headers). A client whose limit is used up is still refused before its API key is checked, and every invalid API key counts against the client, so guessing secrets stays limited. A server batch may be up to 512 KB (`openmetrics.ingest.server-body-max-size`). An event's `timestamp` is kept if it lies between 7 days before and 5 minutes after the receive time (`422 timestamp_out_of_range` otherwise) and decides the event's local date. The optional `context` (`ip`, `user_agent`) of the end user gives the country, browser and visitor hash; it is used in memory only and left out of diagnostics. Without it the server's address is hashed and the browser is unknown (not a bot), so all such events of a server count as one visitor per day. The visitor hash uses the salt of the receive date, because past salts are deleted.

**Public Stats API (Phase 3, #117).** The Stats endpoints (`GET /api/v1/sites/{site_id}/stats/...`, the contract's `apiKey` security scheme) also accept a secret API key with `stats:read`. The `keys` module secures requests to `/api/**` with `Authorization: Bearer om_sk_...` in its own filter chain, before the identity module's chain for access tokens: on a Stats path it checks the key with `ApiKeyAuthenticator` on every request and sets `ApiKeyAuthentication`, which `StatsController` reads to authorize the site through the key's organization (`SiteAccess.readableInOrganization`; a site of another organization is `404`). Everywhere else a key answers `401 unauthenticated`. A key without the scope gets `403 insufficient_scope`; every request counts against the key's rate limit (600 per minute, `RateLimit-*` headers on every answer), and a key runs at most 4 requests at a time (`openmetrics.keys.stats-queries-per-key`, `429` beyond), which bounds its query cost together with the limits of each stats query (5 seconds, rows read, memory). The production proxy routes only these requests to the backend (`GET` on a Stats path with a key, and the event schema reads below, deploy/caddy/Caddyfile). The reference is the documentation site's Stats API page (`docs-site/content/developers/stats-api.md`); the web app's endpoint list (`STATS_OPERATIONS`) is checked against the contract by a test; TenantIsolationIntegrationTests sends another organization's key, and the organization's own key, to every operation of the contract.

**Event Explorer backend (Phase 3, #118, D1).** The `explorer` module (APP role) serves two site-scoped endpoints for members with read access. `GET /api/v1/sites/{site_id}/events` lists the stored events of one environment (`environment`, default `production`; unknown environments are `404`) of the last 7 days by receive time, newest first (or of the last hour or 24 hours, `window`), optionally of one `event_name`, page path (`path`, contains, ignoring case), `country` and property value (`property=name:value`, matched like the deletion criteria: a string, an array containing it, a number or a boolean; `ExplorerFilter`), as `ExplorerEvent`s: the payload's properties as dotted paths, revenue, schema version and validation status, and the enrichment (page, referrer, channel, UTM, location, browser, OS, device, bot flag). Visitor IDs, IP addresses and user agents are never returned. Its cursor carries the receive time and event ID of the page's last row, because an ID alone can name two stored rows (a retry stored twice), and expires after a day. `GET /api/v1/sites/{site_id}/events/stream` (same filters but the window, which `ExplorerFilter.matches` applies to each new event as the list's SQL would) is a server-sent events stream: an `event` message (id = event ID, data = the `ExplorerEvent` JSON) per newly received event and a `heartbeat` comment every 15 seconds without one. `EventFeed` runs one poll per watched site and environment every second (`openmetrics.explorer.*`): it asks ClickHouse for events received since its newest one minus a 5-second overlap, so an event stored late by a slower ingest request is not missed, and skips IDs it already sent; only events received after watching began are sent, and there is no replay with `Last-Event-ID`. A user may hold 5 streams and a process 500 (`429` and `503` with `Retry-After` beyond), streams end after 10 minutes so clients reconnect, and they close when the application stops. Valkey or Redpanda may replace the polling later (open question 13); the web app's Explorer page is #119.

**Event Explorer page (Phase 3, #119, D1).** `/explorer` shows the selected site's environment (the top bar's site and environment) and optionally one event name (`?event=`), a page path, country and property (`?path=`, `?country=`, `?property=`, applied together from a form) and a window (`?window=`); every filter starts the list and the stream over. The server renders the newest 50 events (`listEvents`) and rejected or warned events (`listDiagnostics`); further pages load through server actions, like every other call with the user's access token. The **Events** tab lists the events newest first with page, location and device, a search over the loaded events, and the selected event's validation status, schema version, properties (dotted paths), enrichment and JSON. New events arrive through `/explorer/stream`, a route of the web app that opens the backend's `events/stream` with the session's access token and passes the server-sent events through unchanged, so the token never reaches the browser; the browser's `EventSource` reconnects by itself when the connection drops or the backend ends the stream after 10 minutes, the page then loads the newest page again to fill the gap, and a refused stream (a limit, an outage) is retried after 30 seconds. Pausing holds new events until resumed, and the list keeps at most 1,000. The **Rejected** tab lists the diagnostics of the last 14 days with outcome, reason code, field and the payload as sent; diagnostics are not streamed, so it reads the newest page of its outcome again every 10 seconds while the browser tab is visible and adds new entries at the top. With `API_MOCKING=enabled` the route answers a generated stream (src/mocks/explorer-stream.ts). The link from an event to its schema comes with the schema pages (#120).

**Event Schemas pages (Phase 3, #120, D2, D12).** The observed-properties catalogue is served by the `schemas` module: `GET /api/v1/sites/{site_id}/observed-events` lists the event names a site sent (first and last seen, number of property paths) and `.../observed-events/{event_name}` lists one name's property paths with every type seen, both optionally for one environment (`ObservedEventRepository`, reading ingest's `observed_event_names` and `observed_properties` read-only). `/schemas` lists the selected site's schemas (latest version), a validation-mode menu per environment (`updateEnvironment`, saved as soon as it changes and reset if refused), and the event names sent without a schema (pageviews left out). **Create schema** on such a name opens `/schemas/new?event=…` with one property per observed path: `null` is ignored, integers and decimals together become `decimal` (also in arrays), other mixed types take the first and are flagged for review, a path that is also the start of another path is left out, and at most 50 properties are taken, none required; saving creates version 1. `/schemas/{event_name}` shows a version (`?version=`, latest by default) with all versions, and deletes the schema after confirmation; `/schemas/{event_name}/edit` saves the next version (`updateEventSchema`). The form checks the contract's rules (event name, paths, duplicates, nested paths, allowed values per type, lengths) before sending, and the API's refusals (`forbidden` for viewers, `conflict`, `validation_failed`) are shown as messages. The Event Explorer links an event's schema version to its page.

**Data-quality view (Phase 3, #121, D10).** `GET /api/v1/sites/{site_id}/data-quality` (diagnostics module) reports one environment over the last 1 to 14 UTC days, today included (`days`, default 7), by receipt time. Per event name: `stored` (distinct `event_id`s in `events`, bots left out, warned events included), `duplicates` (the further stored copies, bots left out), and `warned` and `rejected` (the rows of `ingest_diagnostics`, as `listDiagnostics` lists them, never older than its 14 days; a rejected event whose name was not a string counts under `null`). Names are sorted by rejected + warned + duplicates, then stored; at most 500 are listed while the totals count all. `codes` counts the diagnostics per outcome and reason code, and `days` returns the usage ledger's metered rows (`usage_daily`, written by the metering job of section 11.2) for the range. Those differ by design: the ledger's duplicates also count retries ingest acknowledged without storing them, and its rejections also count requests refused as a whole. `/quality` shows the totals with their share of the events received (stored + rejected + duplicates), the table by event name linked to the Event Explorer, the reason codes, and the metered days; the range is `?days=1|7|14`, and the site and environment come from the top bar.

**Traffic spike flags (Phase 4, #338).** `GET /api/v1/sites/{site_id}/traffic-spikes` (diagnostics module, viewer) checks one environment's last 1 to 90 local dates in the site's timezone (`days`, default 30), today included. It counts `events` per `local_date` and local hour of receipt, bots left out, from 28 days before the first date. `TrafficSpikeRule` flags a date when its events are at least 3 times the expected events and at least 100 more. The expected events are the larger of the median of the 28 days before it and the median of the same weekday in the 4 weeks before it, both over days that have events. A date with events on fewer than 7 of those 28 days is not judged. Medians keep growth, weekly patterns and earlier spikes from raising flags or hiding later ones. Each flag carries its peak local hour. Flags are per day, not per hour, because a data deletion request's dates are local dates (section 9.2): the shortcut "Delete this day's events" on the dashboard and on `/quality` asks first, then creates `createDeletionRequest` with `{environment, from: date, to: date}`, which hides exactly the flagged day.

**Playground and test events (Phase 3, #122, D6).** `/playground` edits the body of `POST /t/v1/events` for the site and environment of the top bar, starting from a custom event, a page view (on the site's first hostname) or a purchase with revenue. **Send** passes the text as written to a server action (`sendPlaygroundRequest`), which reads the environment's tracking key from the API with the user's session (the browser never chooses the key) and posts the body to the tracking endpoint at `BACKEND_URL` with `X-OM-Key`: the real pipeline, so invalid JSON, a refused request and every rejected or warned event get the same status and reason codes as from any other client. The request comes from the web server, so it has no `Origin` and only the events' URLs are checked (as for `curl`); the user's `User-Agent` and `X-Forwarded-For` go along, and the backend reads the latter only from a trusted proxy (section 15.2). Unless switched off, each send gives every valid `event_id` a new UUIDv7 in the text itself, so a body sent again is stored instead of acknowledged as a retry, while malformed ids and numbers stay as written. The answer shows the status, the request's reason code, title, detail and request id, and tables of the rejected and warned events (index, code, pointer, detail); the page also shows the code that sends the same events with the tracking script, `curl` and Node.js with a secret API key. The Event Explorer's **Send test event** posts one `test_event` the same way. With API_MOCKING the mock tracking endpoint (`src/mocks/tracking.ts`) mirrors the request checks and the first event checks; schemas, hostnames, personal data and limits are only the backend's.

**Tracker debug build (Phase 3, #123, T9).** Every tracker release has a debug build, `om.debug.<hash>.js`, released and served next to the script (`releases/latest.json` names it under `debug`; the web app serves it at `/s/` without a sign-in and with the same caching). It prints to the console every event sent with `fetch` (and which retry) or `sendBeacon`, ingest's answer with the reason code, pointer and detail of each rejected or warned event or of the refused request (read from the response, so the codes are the API's), events without an answer, and retries. The debug code is compiled in only when the constant `DEBUG` is true (esbuild `define`), so the 2 KB script contains none of it, which the build checks; the debug build has a budget of 4 KB. API & SDKs shows its snippet (tab "Debug build"), and the documentation site explains it (developers/debugging).

**First-party proxy (Phase 3, #123, T8).** A site can load the script and send its events through its own domain, which ad blockers' lists of third-party hosts do not match: a path prefix (for example `/m`) whose `/m/s/` forwards to the script files and `/m/t/v1/events` to ingest, with the snippet's `src` and `data-api` on that prefix. The documentation site (integrate/proxy) shows the setup for Next.js (a rewrite for the script, a route handler for events), Nginx and a Cloudflare Worker, and API & SDKs shows the snippet through the proxy with this release's file (tab "Through a proxy"); none of the setups forwards the website's cookies. Behind such a proxy ingest would see the proxy's address for every visitor, which merges visitors, misplaces them on the map and makes the limit per client a limit for the whole site. The proxy therefore sends a secret API key with `events:write` in `X-OM-Proxy-Key` and the visitor's address in `X-OM-Client-IP` (section 15.2; not `X-Forwarded-For`, which Caddy and Traefik in front of ingest replace when they do not trust the sender). `TrackingController` checks the key through `ProxyKeyCache`, which asks the keys module's `ApiKeyAuthenticator.identify` at most once per key and minute (no rate limit per API key and no write per request, as the proxy sends the key with every page view; a revoked key stops working within that minute), and checks the key's scope and organization like a server request's (`401 invalid_key`, `403 insufficient_scope`); an unknown key also counts against the proxy's own limit per client, which otherwise does not apply. The client is then `ClientAddresses.forwarded`, and everything else is a browser request: the limits per visitor and per tracking key, the `Origin` and hostname checks, the browser body size. A proxy without the key still works, with the drawbacks above. ProxyTrackingIntegrationTests covers both, the refusals, the limits and the checks that still apply.

**JavaScript packages (Phase 3, #124, D8).** Three npm packages share one version: `@openmetrics/tracker` (`packages/tracker`, the module `dist/lib/lib.js` built from `src/lib.ts` with the debug code, next to the script and its releases), `@openmetrics/react` (`packages/sdk-react`: `OpenMetricsProvider`, `useOpenMetrics`, `useTrack`) and `@openmetrics/next` (`packages/sdk-next`: one `OpenMetrics` component for the App Router and the Pages Router). The module keeps one tracker per page: `init` starts it once (React strict mode and remounts count one visit), `track` calls before it are queued (up to 100) and sent after the first pageview, because a child's effect runs before its parent's, and nothing runs without a `window`, so server rendering sends nothing. The React provider takes the key as `trackingKey`, since React strips a prop named `key`. The Next.js component also sends a pageview when `usePathname` or `useSearchParams` change, inside its own Suspense boundary so static pages stay static; the tracker drops a pageview of the page it tracked last, so a navigation it already saw through the History API is not counted twice. `@openmetrics/next` reaches the tracker only through `@openmetrics/react`, so both use the same instance. The SDKs' tests run against the tracker's built module (Turbo builds dependencies first) and check every body against the tracking protocol. release-please (`release-please-config.json`, `.github/workflows/release.yml`) keeps a release pull request with the next version and changelogs, and merging it tags the release. The publish job stages the packages on npm with provenance through npm trusted publishing (OIDC, no npm token in the repository); the trust on npmjs.com allows staging only, so a version is public once a maintainer approves it with two-factor authentication. 0.1.0 was published by hand on 2026-12-26. The documentation site shows the three packages (integrate/frameworks).

**Vue and Node.js SDKs (Phase 3, #125, D8, 7.6).** `@openmetrics/vue` (`packages/sdk-vue`) is an object plugin, `app.use(OpenMetrics, { trackingKey, api })`, that starts the tracker module; it does not import Vue, so it has no Vue dependency, and Vue Router's history mode needs no hook because the tracker follows the History API. `@openmetrics/node` (`packages/sdk-node`, Node.js 18+) sends batches to `/t/v1/events` with the secret API key as bearer and the tracking key in `X-OM-Key`; `visitor` becomes the event's `context`. An event's `event_id` (UUIDv7) and `timestamp` are set when it is tracked and its JSON is fixed then, so a retry sends the identical body. One batch is in flight at a time: at most 100 events and 512 KiB. Network errors, timeouts, `5xx` and `429` are retried up to `maxRetries` with a wait that doubles from `minRetryDelay` with jitter (half to all of it, at most `maxRetryDelay`) and is never shorter than `Retry-After`; a `Retry-After` longer than `maxRetryDelay` (a used-up quota) drops the batch as `delivery_failed` instead of holding it. Other `4xx` are not retried; a `413` is split in two, and per-event rejections drop only those events. The buffer holds `maxBufferSize` events and drops the oldest when full; every undelivered event goes to `onDrop` with a reason (`buffer_full`, `rejected`, `delivery_failed`, `shutdown`, `closed`), and `metrics()` counts them. The interval timer is unref'd; a `beforeExit` hook sends what is left, and `shutdown(timeout)` sends it within a time limit, cutting a retry wait short. The SDKs' tests check every body against the tracking protocol; the Node SDK's run against a fake fetch and local HTTP servers, including a lost answer (the retry has the same event_ids) and a child process that ends without flushing. Both join the linked release version; a new package's first version is published by hand, since trusted publishing needs the package on npm.

**openmetrics CLI (Phase 3, #126, D9).** `@openmetrics/cli` (`packages/cli`, Node.js 18.3+, bin `openmetrics`) has three commands. `validate <files>` checks events from JSON files against the tracking protocol as ingest does: the JSON Schema with Ajv (a copy of `contracts/tracking-protocol.schema.json` ships in the package; a test keeps it equal to the contract), with the reason code of the nearest `x-reason-code` and the server's member order, then the property rules (names, three levels, arrays of one type, 50 properties, 64-bit integers, revenue decimals, `value_truncated`). With `--site` it also checks the site's event schemas exactly as `SchemaValidation` does, in `--mode enforce` (default) or `warn`, and its tests repeat the backend's cases. `send` posts events from files or from `--name` and `-p key=value` in batches of 100 with the secret key and the tracking key, fills in `event_id` and `timestamp`, sends nothing if an event breaks the protocol, retries `429` and `503` after `Retry-After` (three attempts, the same event_ids), and prints rejections and warnings with their pointers. `pull-types --site` writes a TypeScript module: an interface `OpenMetricsEvents` from event name to its properties (dotted paths nested, allowed values as literal unions, required or optional), `schemaVersions`, and `typedTrack`, which narrows the track function of any of the SDKs; a test compiles it with strict settings against the real types of `@openmetrics/node` and `@openmetrics/tracker`. The secret key is read only from `OPENMETRICS_API_KEY`, never from an option. Reading schemas needs the scope `schemas:read` (migration V26): the `keys` filter chain accepts it for `GET` on the four event schema read paths, `EventSchemasController` authorizes the site through the key's organization as the Stats API does, and writes with a key stay `401`. Exit codes: 0 passed, 1 invalid or rejected events, 2 the command could not run. The CLI joins the linked release version.

**Job runner (Phase 4, #335, [ADR 021](adr/021-job-runner.md)).** The `jobs` module stores jobs in PostgreSQL `jobs` (type, JSON payload, optional unique key, status `queued` → `running` → `succeeded`, `failed` or `cancelled`, attempts, due time, claim and lease). Modules enqueue with `JobQueue` (in the caller's transaction, if there is one) and run a type with a `JobHandler` bean. `JobWorker` (worker role) claims due jobs of the types it has handlers for with `FOR UPDATE SKIP LOCKED`, up to `openmetrics.jobs.concurrency` at once. It renews each claim's lease while the job runs; a lapsed lease (a stopped instance) makes the job run again as a new attempt, or fail if it was the last. Failed attempts are retried after a delay that doubles from `retry-delay` up to `max-retry-delay`, with jitter; the last failure fails the job and is reported to error tracking, and the table keeps only the exception's class. Handlers must be idempotent. Finished jobs are deleted after 30 days. Metrics: `openmetrics.jobs.duration` and `openmetrics.jobs.due`.

**Transactional email (Phase 4, #343).** The `mail` module sends the emails of exports, deletions and scheduled reports. `Mailer.send(to, template, variables[, unsubscribeUrl])` checks the address (one mailbox, no display name) and the template's variables, then enqueues an `email` job; it never talks to the SMTP server inside a request. `EmailDelivery` (worker role, only where `spring.mail.host` is set) renders the template and sends it as `multipart/alternative` with a plain-text and an HTML part, with `Auto-Submitted: auto-generated`. An email the recipient did not ask for each time (a scheduled report) gets an unsubscribe link in both bodies and the RFC 8058 headers `List-Unsubscribe` and `List-Unsubscribe-Post: List-Unsubscribe=One-Click`. A failed delivery is retried by the job runner (`openmetrics.mail.max-attempts`, 8, about an hour with the backoff). The templates are files in `src/main/resources/mail` (`<name>.txt`, `<name>.html` and the shared `layout.html`) in English, and in `mail/de` in German (#397), with `{{variable}}` placeholders that are HTML-escaped in the HTML body. Each email goes out in its recipient's language (`Language`, from `users.locale`; the job payload carries it, and a job without one is English): a user's own language, for an invitation the invitee's or else the inviter's, and for a report address without an account the language of the member who added it. Notifications carry their title, text and email variables in every language (`Notice.localized`), and each recipient's is stored and emailed. Logs name the template and the job, never the recipient. Bounces and complaints (#400): the provider posts its events to `POST /api/v1/public/email/events` with the shared token of `openmetrics.mail.webhook-token` in `X-Webhook-Token` (not `Authorization`, which the JWT filter reads; without a token the endpoint answers `404`). `hard_bounce`, `invalid_email`, `blocked` and `spam` add the SHA-256 hash of the lowercased address to `email_suppressions`, and `EmailDelivery` drops an email to a suppressed address, its job succeeding. Without `spring.mail.host` nothing is sent and a warning names the template. The SMTP server is the one Zitadel uses (Brevo in production, Mailpit locally and on staging); deliverability: [production.md](production.md), "Email".

**Data exports (Phase 4, #344, P6).** Owners and admins export a site's raw events or its sessions of a range of local dates, for one environment or all, as one CSV (with a header row) or Parquet file (`/api/v1/sites/{site_id}/exports`). The `exports` module stores the request in PostgreSQL `export_jobs` and enqueues an `export` job. The worker counts the rows (at most 50 million, or the export fails with `too_large`), then ClickHouse streams the result straight into the object storage bucket (`INSERT INTO FUNCTION s3`), so the data never passes through the backend; custom properties become JSON text per type in both formats. The requester gets an email with a download link. The `storage` module signs requests with AWS Signature Version 4 itself, path-style, so any S3-compatible store works: links are presigned GETs valid for 24 hours, and never after the file is deleted, 7 days after it was ready (`ExportCleanup`). A bucket lifecycle rule deletes anything older than 8 days as a safety net. Every object of a site lies under `sites/<site id>/`, and site deletion's `object_storage` store deletes and verifies that prefix (section 9.2); links already handed out stop working, copies already downloaded are outside our control. An organization has at most 2 open exports. Lightweight-deleted rows (data deletions) are never exported. **Scheduled exports:** a site has at most 5 export schedules (`export_schedules`), daily, weekly (Monday to Sunday) or monthly. Every 5 minutes `ExportScheduling` locks the due schedules (`FOR UPDATE SKIP LOCKED`, so workers never run one twice) and queues an ordinary export of the last whole period that ended before the run day, in the site's timezone; the next run is at 06:00 local time on the day after the current period ends, after the nightly session rollups. A schedule whose organization already has 2 open exports stays due and runs on a later tick. Its exports carry `schedule_id`, and their link goes to whoever created the schedule.

**Data imports (Phase 4, #345, P7).** Owners and admins import history from a Google Analytics 4 BigQuery export (newline-delimited JSON) or a CSV file of the documented format (docs-site, "Import data"). Creating an import (`/api/v1/sites/{site_id}/imports`, PostgreSQL `import_jobs`) returns a presigned `PUT` link to `sites/<site id>/imports/<id>` in the object storage bucket; the signature covers `content-length`, so the store refuses a file of another size. Starting it checks the upload and enqueues an `import` job. The worker streams the file, maps each row (`CsvRows`, `Ga4Rows`) and hands it to the Ingest module's `EventImports`, which applies the tracking rules (names, URLs, revenue, properties), page and referrer parsing and channels, and writes the row in the events table's columns into the ClickHouse staging table `import_staging` (partitioned by import). A row's local date must lie within the site's retention, not after today, before the first day the site tracked data in the environment, and outside earlier imports, so no day is counted twice. Only when the whole file is read and no row is bad are the staged rows copied into `events`, marked with `import_id`; otherwise the import fails with its first 100 bad rows and nothing is added. The staged rows and the file are removed either way, and the rollups of the imported days are rebuilt (`rollup-rebuild`). Imported events are received at their own time and their visitor IDs are a daily hash of the file's visitor key, so usage metering never counts them and visitors stay apart across days; retention (TTL, query hiding, `RetentionEnforcement`) and deletion requests apply to them like to tracked events. Limits: 512 MiB, 10 million rows, one open import per organization.

**Per-site retention (Phase 4, #336, P4, 9.1).** `sites.retention_months` is 1, 3, 6, 12 or 24 (the default and the most; the ClickHouse TTLs stay at 24 months). It is read and changed through the site (`retention_months` on `getSite` and `updateSite`, owners and admins), and every change is audited (`site.retention_changed`). The stats queries take each site's first kept date (its local today minus its retention) from `ReadableSite`: a preset range is cut to it, and a custom range or comparison before it is refused with `validation_failed`, so lowered retention hides older data at once. `RetentionScheduling` enqueues the job `retention-enforcement` once per UTC date (job key); `RetentionEnforcement` (privacy module, worker role) finds the active sites that keep less than 24 months, counts their expired rows in every ClickHouse table with `site_id` and `local_date` (a test keeps the list complete), and starts one `DELETE` mutation per table that has some, covering all such sites. It does nothing while an earlier retention mutation still runs, and logs each run's sites, rows and tables. Sites being deleted are left to their deletion request.

**Personal-data guard (Phase 3, D11).** Ingest checks every string property, and every string in an array, for values that look like an email address, a phone number in international (`+49 …`) or grouped form, a payment card number (Luhn check), an IBAN (mod-97 check) or an IPv4 address (`ingest/PersonalData`). Each site chooses what happens (`personal_data_guard`, default `warn`): `warn` stores the event with the status `warned` and answers a `personal_data_suspected` warning per property or URL part; `block` rejects the event with `422 personal_data_blocked` and its property's pointer, and the batch's other events are stored. The check runs after the hostname check and before the schema check. Values that look like personal data are replaced with `"[redacted]"` in the payloads of diagnostics, whatever the guard. The parts of the URLs that are stored are checked too: the path (also percent-decoded) and the five UTM values of `url`, and the path of `referrer`, with the pointer `/events/<i>/url` or `/events/<i>/referrer` and a detail naming the part; the rest of the query strings is never stored. Names, postal addresses and IPv6 addresses are not detected.

**Diagnostics (Phase 3).** Ingest records every event it rejects or stores with a warning in the ClickHouse table `ingest_diagnostics`: the reason code, pointer and detail of the response, the event ID and name as sent, and the event as sent, with the query and fragment of `url` and `referrer` removed and cut to 1,024 characters. It writes one asynchronous insert per request that does not wait for the flush, so a diagnostic is readable within about a second, and a failed insert is only logged and counted (`openmetrics.ingest.diagnostics.dropped`); recording never changes the answer. Requests refused as a whole (unknown key, wrong origin, a body that is not JSON) are not recorded. The `diagnostics` module serves them newest first through `listDiagnostics`, per environment, filtered by outcome, reason code and event name. Rows are kept for 14 days (TTL; the query hides older rows before their partition is dropped) and are deleted with the site.
| 4 | `jobs` (job runner), `export_jobs`, `import_jobs`, `report_definitions`, `scheduled_reports`, `shared_links`, site retention and privacy settings |
| 5 | `plans`, `subscriptions`, `entitlements`, `usage_periods`, `invitations`, `notifications`, `notification_settings`, `admin_audit`; `editor` role |
| 7 | `sso_connections`, `scim_tokens`, `custom_roles`, `role_permissions`, `site_permissions`, `ip_allowlists` |
| 8 | `integrations`, `webhooks`, `webhook_deliveries` |

Flyway migrations only. Changes follow the **expand → migrate → contract** pattern, so each release works with the previous schema (required for zero-downtime deploys and self-hosted upgrades).

### 8.2 ClickHouse `events` table (Phase 1)

| Column | Type | Notes |
| --- | --- | --- |
| `site_id` | `UUID` | The site's ID in PostgreSQL and the API (UUIDv7) |
| `environment` | `LowCardinality(String)` | Derived from the key; `production` in Phase 1 |
| `local_date` | `Date` | Site-local date at receive time; also the salt period |
| `timestamp` | `DateTime64(3, 'UTC')` | Event time (receive time for browsers) |
| `received_at` | `DateTime64(3, 'UTC')` | Used for usage metering and late-event handling |
| `event_id` | `UUID` | |
| `name` | `LowCardinality(String)` | |
| `visitor_id` | `UInt64` | Daily hash |
| `hostname`, `pathname` | `String` | Query strings removed except allow-listed UTM parameters |
| `referrer_host`, `referrer_path`, `channel` | `String` / `LowCardinality(String)` | |
| `utm_source`, `utm_medium`, `utm_campaign`, `utm_term`, `utm_content` | `String` | |
| `country_code`, `region`, `city` | `LowCardinality(String)` / `String` | Region and city (English names) only with a city-level GeoIP database, and only with a country (Phase 2) |
| `browser`, `browser_version`, `os`, `os_version`, `device_type` | `LowCardinality(String)` | |
| `props_string` | `Map(LowCardinality(String), String)` | Typed property maps; each flattened path goes into the map that matches its type |
| `props_number` | `Map(LowCardinality(String), Float64)` | Integers within ±2^53 are exact; schemas (Phase 3) distinguish integer and decimal for validation and type generation |
| `props_bool` | `Map(LowCardinality(String), Bool)` | |
| `props_array` | `Map(LowCardinality(String), Array(String))` | Element type recorded in the observed-properties catalogue and, later, in the schema |
| `props_null` | `Array(LowCardinality(String))` | Paths explicitly sent as null |
| `revenue_amount` | `Nullable(Decimal(18, 4))` | Original currency |
| `revenue_currency` | `LowCardinality(String)` | ISO 4217 |
| `schema_version` | `Nullable(UInt32)` | |
| `validation_status` | `Enum8('unvalidated', 'valid', 'warned')` | Rejected events are never stored here |
| `is_bot` | `Bool` | Kept for transparency; excluded from metrics |
| `ingest_version` | `LowCardinality(String)` | For debugging and reprocessing |

Typed maps were chosen over the ClickHouse `JSON` type because many tenants with different property names would create a very large number of dynamic paths in one table, which makes performance hard to predict. The benchmark before Phase 3 confirmed it: with 1,003 tenants and about 40,000 paths, the `JSON` table could not be loaded and merged within 12 GiB, and reading whole property sets was 17–54 times slower (ADR 009, #109).

### 8.3 Query workload and ordering key

**Expected workload** (almost all queries filter by site, environment and date range):

| Query | Frequency | Served by |
| --- | --- | --- |
| Pageviews and visitors over time | Every dashboard load | Daily rollup (closed days), raw (today) |
| Top pages, referrers, channels, campaigns | Every dashboard load | Dimension rollups (Phase 2), raw for filtered views |
| Countries, devices, browsers, OS | Every dashboard load | Dimension rollups |
| Custom event counts by name | Events page | Daily rollup by name |
| Event property breakdowns | Events page, reports | Raw (filtered by name) |
| Sessions, bounce rate, duration | Phase 2 dashboard | `sessions` table (built days), raw (other days) |
| Entry and exit pages, time on page, scroll depth | Reports → Engagement | Raw, with the sessions SQL (`SessionsSql.pageviews`); a pages rollup when ranges get too slow (issues.md) |
| Goals, conversions, funnels | Phase 2 | Raw, with the sessions SQL (funnels through `SessionsSql.funnel`, an ordered walk over each visit's events, not `windowFunnel`, which fails for repeated or overlapping steps) |
| Revenue | Goals (revenue goals), Reports → Conversions | Raw (events with revenue), joined with `fx_rates` (ASOF JOIN) and converted in the backend |
| Event Explorer (latest events, filters) | Phase 3 | Raw, ordered by time |
| Usage metering | Daily | Raw, by `received_at` |
| Deletion and retention | Rare | Raw and derived tables |

**Ordering key** of `events` (the starting hypothesis, confirmed by the benchmark, [ADR 019](adr/019-clickhouse-ordering-key.md)):

- `PARTITION BY toYYYYMM(local_date)`
- `ORDER BY (site_id, environment, local_date, name, timestamp)`

This prunes well for the dominant filter (site, environment, date) and for queries restricted to one event name (pageviews, or one custom event). `visitor_id` is left out of the key: it does not help filtering and makes the key wider.

**Before the key was fixed**, a benchmark in Phase 1 generated synthetic data for small, medium and large sites (10 thousand, 1 million and 100 million events per month) and measured the queries above that read raw events against alternatives:

- `(site_id, environment, local_date, timestamp)`, without `name`
- the hypothesis plus data-skipping indexes on `pathname` and `name`
- projections for alternative orders

The results are recorded in [ADR 019](adr/019-clickhouse-ordering-key.md): the hypothesis reads far fewer rows for queries restricted to event names, the skip indexes prune nothing, and the projection doubles storage without helping the workload. The benchmark is `pnpm benchmark:ordering-key` ([tools/benchmark](../tools/benchmark/README.md)). Changing the key later requires creating a new table and copying data. That is possible but costly, which is why the benchmark came first.

**Schema evolution** is additive where possible: new columns, new rollups, new projections. A table rewrite is a planned migration with a runbook, not something we promise never to need.

### 8.4 Rollups and derived tables

| Object | Phase | How it is built | Duplicate and late-event handling |
| --- | --- | --- | --- |
| `events_daily` (per site, environment, local date, event name: event counts, visitor uniques) | 1 | Scheduled job for closed days; recomputes the last 7 days to include late server-side events | Deduplicated by `event_id` while building |
| `sessions` | 2 | Scheduled job for each start date once the day after it has closed too (so sessions across midnight are complete); query-time computation, with the same SQL, for the other days | Same; reads the day before and after each start date for sessions across midnight |
| `pages_daily` (per site, environment, start date and page: entries, bounces, exits, pageviews, timed pageviews and their time, visits, scrolled visits and their depth; Reports → Engagement) | 2 | Scheduled job for the start dates of `sessions`, from the same session SQL; the pages query adds built dates and raw dates, and filtered queries read the raw events | Same as `sessions` |
| `breakdowns_daily`: dimension rollups (per site, environment, local date, dimension and value: visitors and pageviews; every breakdown dimension, such as pages, sources, geography, devices and campaigns) | 2 | Scheduled job for closed days, like `events_daily`; progress per dimension, so a dimension added later is read raw until its days are built. Breakdowns add built days and raw days | Same |
| `ingest_diagnostics` (rejections, warnings) | 3 | Written by ingest; TTL 14 days | n/a |
| Import staging tables | 4 | Import jobs (`import_staging`, one partition per running import) | Validated before merge; dropped when the import ends, and with the site |

Building rollups with a job (instead of insert-time materialized views) costs some freshness for closed days but gives deduplication, late-event correction and easy rebuilds after deletions. Visitor counts in rollups are exact distinct counts per day. Approximate functions are used only if benchmarks require it, and the glossary states where they are used.

### 8.5 Revenue model (reporting from Phase 2)

- **Storage:** amounts are stored in the **original currency** with the event (`revenue_amount`, `revenue_currency`). Amounts are never converted at ingestion.
- **Reporting currency:** each site has a reporting currency (`sites.reporting_currency`, default EUR; the euro or a currency of the ECB reference rates). Reports convert at the **reference rate of the event's local date**: the ECB euro reference rates, loaded by the job `fx-rates` into the ClickHouse table `fx_rates` and joined with an ASOF JOIN, so a day without rates (weekend, holiday, today before about 16:00 CET) uses the last earlier rate, up to 7 days back. Not a ClickHouse dictionary, as first planned: a dictionary over a ClickHouse table needs a database user's credentials in its definition. An amount without such a rate is left out of the converted totals and counted per original currency. Reports say which rates were used (`stats/revenue`, `rates`). Totals by original currency are also available, exact.
- **Timing:** revenue belongs to the event's time (the transaction time), not to the time a report is run.
- **Refunds and cancellations:** sent as a `refund` event with a positive amount and an `order_id` property; a negative amount on another event also counts as a refund of its absolute amount, as the tracking protocol allows. **Net revenue = gross revenue − refunds**, with refunds attributed to the refund's date. Attribution of refunds back to the original order's date is a possible later option.
- **Validation:** Phase 3 schemas can mark events as revenue events, require `revenue` and restrict currencies.
- **Not a financial system:** revenue figures are analytics, not accounting records. The documentation says so.

---

## 9. Data lifecycle: retention, deletion and backups

### 9.1 Retention expiry (automatic)

| Phase | Mechanism |
| --- | --- |
| 1 | One default retention period for all sites: **24 months** (approved; section 21.1). ClickHouse `TTL` on `local_date` with `ttl_only_drop_parts` and monthly partitions drops whole expired partitions. The query layer also hides data older than the retention period, so expired data is invisible immediately even if it is physically removed up to one month later. This is documented. |
| 4 | Per-site retention. A daily **retention enforcement job** deletes each site's expired data in batches (raw events, sessions, rollups, diagnostics). The table TTL stays as a safety net at the maximum retention any plan allows. Lowering a site's retention applies to existing data at the next run; raising it applies only to data that still exists. |

Retention expiry is **not** a deletion request: it is a scheduled, policy-driven removal and is logged per run, not per customer request.

### 9.2 Customer-requested deletion

Every deletion goes through a **deletion request** (from Phase 1 for site and account deletion; Phase 4 adds granular deletions).

**States:** `requested` → `scheduled` → `running` → `verifying` → `completed`, or `failed` (retried, then escalated to the operator), or `cancelled` (only before `running`; an account deletion can have a short grace period before it is scheduled).

**Per-store tasks** (`deletion_tasks`), each with its own status:

| Store | Action |
| --- | --- |
| PostgreSQL | Immediate: site and keys disabled at request time; rows deleted in the task |
| ClickHouse `events`, `sessions`, rollups, `ingest_diagnostics` | `DELETE` mutations, batched once a day across pending requests (a mutation rewrites data parts, so batching keeps the cost down) |
| Query caches | Invalidated for the site |
| Exports in object storage | Deleted for the site; export links already downloaded are outside our control (documented) |
| Usage ledger | **Kept**: aggregated counts without personal data, needed for invoices and legal retention of billing records |
| Backups | Not edited. Deleted data expires when the backups that contain it age out (backup retention, for example 30 days). This is stated in the documentation. |

**Verification:** after the mutations finish (checked in `system.mutations`), a query confirms that no rows match the deletion predicate in any table. A request younger than the longest query cache lifetime (a minute) waits for the next check instead of failing. Only then does the request move to `completed` with a timestamp.

**Organization deletions:** an owner deletes an organization (`DELETE /api/v1/organizations/{organization_id}`) with a request of the scope `organization`. In the same transaction every member and open invitation is removed, so nobody reaches it any more, and each active site gets its own site deletion request. The request is scheduled at once (no grace period) and runs after its sites' requests are done, deleting the organization with its settings, plan and billing customer. It is refused for the caller's only organization and while a subscription renews (`409 subscription_active`).

**Granular deletions (Phase 4, #337):** a deletion request with the scope `data` deletes a site's events that match every given criterion: an environment, a range of local dates (the site's timezone), an event name and a property value (a string, an array element, a number or a boolean). Only events received before the request are deleted. Owners and admins create them in the Management API (`POST /api/v1/sites/{site_id}/deletion-requests`); a site has at most 20 open ones.

- **Invisible at once:** the request enqueues a job ([ADR 021](adr/021-job-runner.md)) that removes the matching rows of `events` and `ingest_diagnostics` with lightweight `DELETE`s, which hide them from every query at once, records the affected local dates, and enqueues a rebuild of those days of `events_daily`, `sessions` (with the day before) and `breakdowns_daily` under each rollup's lock. Days outside the rollups are read from the raw events. Diagnostics are matched by environment, event name and the dates with a day's margin, not by property: their raw payload cannot be matched reliably, so more of them are deleted rather than fewer.
- **Deleted within 7 days:** the daily run deletes the rows that were not hidden with a mutation on the same predicate, then rewrites the parts that hold hidden rows (`APPLY DELETED MASK`).
- **Verified:** no matching row is left on disk (`apply_deleted_mask = 0`), and the rollup rebuild succeeded.
- **Not cancellable:** the data is hidden as soon as the request is accepted, so there is nothing to cancel.
- **Deleting an environment** (`DELETE /api/v1/sites/{site_id}/environments/{environment}`, not `production`) removes it and its tracking keys at once and records a data deletion of the environment. Ingest may accept a cached key for up to `openmetrics.ingest.key-cache-ttl`, so this request deletes events received up to `received_before`, 5 minutes after it (`openmetrics.privacy.environment-deletion-cutoff`), and its hiding job runs then. Until its events are hidden, an environment with the same name cannot be created again. A restore removes the environment again (`deletes_environment` in the journal).
- **Personal data in the request:** the property value may itself be personal data. It is not written to the audit log, and it is cleared 35 days after completion (`openmetrics.privacy.deletion-criteria-retention`), once no backup holds the deleted data.

**Audit:** every request records who requested it, the scope, each task's result, the verification result and the completion time.

**Guarantee (approved 13 December 2026):** data is invisible in the product immediately, deleted from live systems within **7 days**, and gone from backups within the **backup retention period**.

**Restores:** if a backup is ever restored, deletion requests completed after the backup's timestamp must be applied again. A copy of the deletion journal is written to append-only object storage, separate from the database backups, so it survives a database restore. The restore runbook includes this step. The journal carries a data deletion's criteria, and re-applying it enqueues the hiding job again. Every backup run also writes each site's retention period, and a restore sets the newest one again, so data hidden by a period lowered after the backup stays hidden and a retention run deletes it again (#352).

### 9.3 Salts and historical visitor hashes

Deleting daily salts means **nobody, including us, can recompute a stored `visitor_id` from an IP address and user agent** once its day has ended: the salt of the previous day is deleted about 45–60 minutes after local midnight, and leaves the memory of the ingest instances within an hour after its last use. Historical hashes still link a visitor's events **within the same day** (and, for a visit that goes on across midnight, until it ends: section 6.3), which is what the daily and session metrics need. Whether the stored data counts as anonymous or pseudonymous under data protection law is a legal question; Open Metrics does not claim either (section 15.4). A possible further step is replacing `visitor_id` with null in raw events older than N days, once their rollups and sessions are built. This removes even within-day linkability for old data, at the cost of not being able to recompute visitor metrics for new filters on old data. Section 21 lists it as an open question.

### 9.4 Backups

| | Phase 1 | Later |
| --- | --- | --- |
| PostgreSQL | Nightly logical or physical backup to object storage in another location; WAL archiving evaluated | Point-in-time recovery (Phase 5, #399): a nightly base backup and the WAL uploaded every minute, so PostgreSQL can be recovered to any second of the last 30 days; tested and timed in the restore drill ([backups.md](backups.md)) |
| ClickHouse | Nightly `BACKUP` to S3-compatible storage (incremental against a weekly full) | More frequent incrementals if cost allows; replication (Phase 6) |
| Retention of backups | 30 days (proposed) | Same, documented |
| Restore test | Once before Phase 1 is done, then on a schedule (at least quarterly), timed | Automated restore drill |
| Encryption | Encrypted at rest in object storage; separate credentials | Same |

---

## 10. API boundaries and credentials

### 10.1 Four API surfaces

| Surface | Path | Purpose | Authentication | Authorization | Rate limits | Versioning |
| --- | --- | --- | --- | --- | --- | --- |
| **Tracking API** | `/t/v1/events` | Receive browser and server events | Browser: public tracking key (an identifier, not a secret). Server: secret API key (Phase 3) plus the site's tracking key. | Key → site and environment; hostname checks for browser keys; key scope `events:write` for secret keys | Per key, per IP (browser), per plan quota | `/t/v1`; the protocol schema version is tied to it |
| **Management API** | `/api/v1/...` (sites, keys, goals, schemas, members, settings) | Configure the product | User session through the BFF (OIDC access token). Secret API keys with management scopes later (Phase 3+). | Membership role checks; site access | Per user and per key | `/api/v1`; documented, stable once marked public |
| **Stats API** | `/api/v1/sites/{site_id}/stats/...`, `/api/v1/sites/{site_id}/events` (reading raw events) | Read analytics data | User session (Phase 1). Secret API key with `stats:read` scope (Phase 3, when the Stats API becomes public). The event schema reads (`GET /api/v1/sites/{site_id}/event-schemas...`) also accept a key with `schemas:read` (Phase 3, #126, for the CLI). | Membership role or key scope, per site | Per user and key, plus query cost limits | `/api/v1` |
| **Admin API** | `/internal/admin/v1/...` | Customer operations for staff | Staff identity with MFA, separate OIDC client | Staff roles; customer-consented access for data views; every call audited | Per staff user | Internal, unversioned for customers |

**Resolved path inconsistency:** ingestion lives **only** under `/t/v1/`, and reading lives **only** under `/api/v1/`. `POST /t/v1/events` writes events; `GET /api/v1/sites/{site_id}/events` reads them (Event Explorer, Phase 3; site-scoped like every other read). The `/t/` prefix also makes it easy for the reverse proxy to route ingestion to separate instances later.

**The Admin API** runs on a separate port that the public reverse proxy does not route; the admin console reaches it over a private network.

### 10.2 Credential types

| Credential | Secret? | Can it read analytics? | Storage | Lifetime |
| --- | --- | --- | --- | --- |
| **Public tracking key** (`om_pk_...`) | No; visible in every page source | **Never** | Plain in PostgreSQL | Until rotated by the customer |
| **Secret API key** (`om_sk_...`, Phase 3) | Yes | Only with `stats:read` scope (Stats API) or `schemas:read` (event schema reads), for its organization's sites | SHA-256 hash of a high-entropy random key; shown once at creation; prefix stored for identification | Until revoked; rotation supported |
| **User access token** (OIDC) | Yes | Per memberships and roles | Never in the browser; held by the BFF in an encrypted HTTP-only session cookie | Short-lived; refreshed on the server |
| **Dashboard permissions** | n/a | Yes, as granted | PostgreSQL memberships and roles | Managed by organization admins |
| **Shared dashboard link** (Phase 4) | Yes (unguessable token) | Read-only for one site and the shared views; optional password; revocable | Hashed token | Until revoked or expired |

A test suite checks that every Stats and Management endpoint refuses public tracking keys.

### 10.3 Contracts, generation and errors

| Topic | Approach |
| --- | --- |
| Contracts | `contracts/openapi.yaml` (Management, Stats, Admin) and `contracts/tracking-protocol.schema.json` (Tracking), versioned independently |
| Generation | TypeScript types and client for web, admin and JS SDKs; Spring interfaces for the backend; MSW handlers and fixtures; API reference for the docs site |
| Errors | RFC 9457 problem details with stable `type` URIs and reason codes, shared by the Tracking API, other APIs and Phase 3 diagnostics. Catalogue and format: `contracts/reason-codes.yaml`, `contracts/problem-details.schema.json`, rules in `contracts/reason-codes.md` |
| Pagination and filtering | Cursor pagination; filters as allow-listed `dimension operator value` triples |
| Idempotency | `event_id` on events; `Idempotency-Key` header on Management API writes |
| Rate limits | Returned in `RateLimit-*` headers; `429` with `Retry-After` |
| Deprecation | A deprecated version is supported for at least 12 months after its successor is released |
| SDKs | Thin, idiomatic hand-written SDKs on generated types, each with contract tests against the schemas |
| Integrations | Outgoing connectors (Slack, webhooks, warehouse export) run as jobs with retries and delivery logs; incoming integrations use OAuth with tokens encrypted at rest |

---

## 11. Usage metering and billing

### 11.1 What counts as a billable event

| Situation | Billable? |
| --- | --- |
| Event accepted and stored (including `warned`) | Yes |
| Event rejected (validation, limits, unknown key) | No |
| Duplicate (same `event_id` already counted) | No |
| Event flagged as bot | No (stored for transparency, not billed) |
| Request refused with `503` (storage unavailable) | No; it was never accepted |
| Events in non-production environments | To be decided (section 21); recommendation: counted separately with their own allowance |
| Later deleted by the customer or expired by retention | Still billable for the period in which it was accepted; deletion does not change closed usage |

### 11.2 The usage ledger (from Phase 1)

- A **daily metering job** runs for each **closed UTC day** (with a grace period of a few hours). It counts distinct `event_id`s by `received_at` per site and environment, excluding bots. It writes **immutable** rows to `usage_daily` in PostgreSQL: organization, site, environment, day, accepted count, duplicate count, rejected count (from ingest counters), job run ID.
- Rows for a closed day are not changed afterwards. Corrections are new, explicit adjustment rows with a reason.
- Before a deletion request runs, the metering job **closes any open day** for the affected site, so deletions cannot reduce usage that has not been recorded yet.
- **Reconciliation:** ingest counts the events it stored per UTC day, site and environment (with the rejected events and acknowledged retries) and adds them to PostgreSQL every few seconds (`ingest_daily_counts`); it also exports the stored events as a metric. When a day is metered, its counts are compared with the events in ClickHouse, and a deviation above 0.5% raises an alert (an error log and a metric).
- Using `received_at` (not event time) means late server-side events count in the period in which we received them.

### 11.3 Billing on top of the ledger (Phase 5)

- Billing periods sum `usage_daily` rows into `usage_periods`.
- **Plan changes:** Stripe handles proration of the subscription price. Usage limits are evaluated against the current period's ledger total and the plan in force on each day.
- **Plans, prices and the limit numbers** are decided in [ADR 022](adr/022-plans-limits-and-prices.md): soft limit at 80 %, a 7-day grace period, production events billed and other environments counted separately.
- **Limits:** soft limit → notification → grace period → hard limit. At the hard limit, the site's tracking key returns `429` with a reason code (`quota_exceeded`) and the dashboard shows it. Customers are warned before any data is refused.
- **Entitlements** (plan → features and limits) are checked in one place, so cloud plans and self-hosted licences use the same mechanism (section 18).
- In Phase 1, usage is shown on Billing & Usage and used for abuse protection, but nobody is charged.

---

## 12. Technology introduction matrix

| Technology | Problem it solves | Introduce in | Trigger (if later) | Until then | Can it be added later without redesign? |
| --- | --- | --- | --- | --- | --- |
| **Next.js, React, TypeScript** | Dashboard UI, server rendering, BFF | In place | — | — | — |
| **OpenAPI 3.1, JSON Schema** + generators | One contract for backend, frontend, SDKs and docs; fixtures | Phase 0 | — | — | — |
| **Java 25 + Spring Boot 4** (one modular monolith) | Backend: APIs, ingestion, jobs; mature security and data access | Phase 1 | — | — | — |
| **PostgreSQL** | Transactional data, usage ledger, salts, audit | Phase 1 | — | — | — |
| **ClickHouse** (single node) | Analytical storage and fast aggregation; TTL safety net | Phase 1 | — | — | Replication and sharding do not change the schema if the key starts with `site_id` |
| **Identity provider** (managed Zitadel recommended; section 5.6) | Login, MFA, social login, later enterprise SSO and SCIM | Phase 1 | — | — | Standard OIDC on both sides keeps it replaceable |
| **Docker + Docker Compose** | Reproducible local development and deployment | Phase 0 (local), Phase 1 (deploy) | — | — | Same images later run on Kubernetes |
| **Coolify** (optional) | Git-based deploys, TLS, zero-downtime rollouts on our own VMs | Phase 1 | — | Compose with CI deploy scripts | Replaced when Kubernetes is triggered |
| **Object storage (S3-compatible)** | Off-site backups; deletion journal; later exports and imports | Phase 1 | — | — | Yes |
| **Error tracking** (managed Sentry-compatible service, or GlitchTip) | Exceptions in web and backend, with IP and header scrubbing | Phase 1 | — | — | Yes |
| **Uptime monitoring, health checks, structured logs** | Know when the service is down and why | Phase 1 | — | — | Yes |
| **Prometheus + Grafana** | Metrics, dashboards, alerts | Phase 2–5 | Paying customers, or more than one backend instance | Actuator metrics and logs | Yes; Micrometer from Phase 1 |
| **PostgreSQL-backed job runner** (our own, [ADR 021](adr/021-job-runner.md)) | Reliable background jobs with retries and visibility | Phase 4 | Jobs beyond simple scheduled tasks (exports, imports, granular deletion) | Spring scheduled tasks with a database lock (rollups, metering, retention, deletion) | Yes, behind the job boundary |
| **Worker role** (same image) | Isolates long jobs from API latency | Phase 4–6 | Jobs measurably affect API response times | Jobs run in the main process | Yes; role setting (section 5.3) |
| **Stripe** | Subscriptions, invoices, tax, customer portal | Phase 5 | — | Free early access | Yes; entitlements in one place |
| **OpenTofu** | Reproducible infrastructure | Phase 5 | Before charging customers, or when there are more than two servers | Documented manual setup and scripts | Yes |
| **Valkey** | Shared state across instances: rate limits, recent `event_id`s, active-visitor map, cache, real-time fan-out | Phase 6 | More than one ingest or app instance where the in-process state must be shared | In-process state on a single instance | Yes, as a refactoring of the affected classes. No speculative interfaces are built now. |
| **Redpanda** (Kafka API) | Durable, replicated buffer between ingestion and storage; accepting events during ClickHouse outages; several consumers | Phase 6 | Ingestion must keep accepting during ClickHouse outages; sustained volume beyond what direct inserts handle; several independent consumers | Direct insert through `EventWriter` | Yes, behind `EventWriter`; the worker role becomes the consumer |
| **ClickHouse replication** (ClickHouse Keeper) or managed ClickHouse | No single point of failure for stored events | Phase 6 | Commercial SLA, or data volume where restore time exceeds the RTO | Single node with backups | Yes (`ReplicatedMergeTree` migration) |
| **Managed PostgreSQL or HA PostgreSQL** | Failover for transactional data | Phase 5–6 | Paying customers with an availability target | Single instance with backups | Yes |
| **Kubernetes + Helm** | High availability, autoscaling, rolling deploys across nodes; Helm for enterprise self-hosters | Phase 6 (cloud, if justified), Phase 7 (Helm for self-hosters) | High availability that VMs and managed services cannot provide simply; autoscaling; enterprise demand for Helm | Compose / Coolify, managed databases | Yes; 12-factor containers, health probes and environment configuration from Phase 1 |
| **Argo CD** | GitOps deploys on Kubernetes | With Kubernetes | Kubernetes adopted | CI deploys | Yes |
| **OpenTelemetry, Loki, Tempo** | Distributed tracing, central logs | Phase 6 | Several instances; latency that is hard to diagnose | Structured logs and metrics | Yes |
| **CDN / WAF** | Fast script delivery; protection of the public endpoint | Phase 1 (CDN for the script only), Phase 6 (WAF) | Abuse or volume from many regions | Reverse proxy | Yes |

**High availability without Kubernetes:** managed PostgreSQL, managed or replicated ClickHouse, and two VMs behind a load balancer may provide enough availability before Kubernetes is justified. Phase 6 chooses the simplest option that meets the measured need.

**Rule:** a technology from a later phase is introduced early **only** when its trigger is measurably reached. The decision is recorded in an ADR.

---

## 13. Phased roadmap

### 13.1 Overview

| Phase | Name | Usable outcome | Relative effort (preliminary) |
| --- | --- | --- | --- |
| 0 | Foundations and contracts | Prototype on a production-ready repository, with contracts and CI | S |
| 1 | Core platform | **First usable product:** sign-up, sites, tracking, accurately defined core metrics, privacy foundations | XL |
| 2 | Complete analytics | Sessions, acquisition, engagement, filters, comparisons, goals, funnels, revenue, reports | L–XL |
| 3 | Developer analytics platform | Schemas, validation, diagnostics, environments, Event Explorer, playground, API keys, SDKs, CLI | L |
| 4 | Privacy, data management, advanced reporting | Per-site retention, granular deletion, export and import, custom and scheduled reports, public dashboards | L |
| 5 | Commercial SaaS | Billing, plans, limits, teams, notifications, admin console, legal and support readiness: **commercial launch** | L–XL |
| 6 | Production and scale | High availability and stronger delivery guarantees, as triggered by measured needs | L |
| 7 | Self-hosted and enterprise | Supported self-hosted edition (Compose and Helm), SSO, SCIM, granular permissions, audit export | L |
| 8 | Ecosystem and maturity | More SDKs and integrations, webhooks, plugins, languages, cohorts; demand-driven backlog | Ongoing |

**Effort labels are preliminary** (S < M < L < XL). They are not commitments. Real estimates are made at the start of each phase from its issue breakdown. AI assistance speeds up writing code. It does not remove the time needed for design decisions, review, testing, operations, security, legal review and user feedback.

### 13.2 Dependencies between phases

```mermaid
flowchart TD
    P0[0 Foundations] --> P1[1 Core platform]
    P1 --> P2[2 Complete analytics]
    P1 --> P3[3 Developer platform]
    P2 --> P4[4 Data management and reporting]
    P1 --> P4
    P1 --> P5[5 Commercial SaaS]
    P4 -. job runner, deletion .-> P5
    P5 --> P6[6 Production and scale]
    P5 --> P7[7 Self-hosted and enterprise]
    P6 -. Helm, IaC .-> P7
    P7 --> P8[8 Ecosystem]
```

- **Phases 2 and 3 are independent after Phase 1.** They can run in either order or interleaved. Only specific features depend on each other: goals on custom events with schema-defined properties need both, and are built when the second of the two lands.
- **Phase 4's custom report builder** depends on Phase 2's stable dimensions and metrics. Per-site retention and granular deletion only depend on Phase 1.
- **Billing (Phase 5)** depends on the usage ledger (Phase 1), the job runner and deletion lifecycle (Phase 4) and the operational baseline (section 17).
- **Phase 6 items can be pulled forward** whenever their trigger is reached.

### 13.3 Definition of done for every phase

In addition to its own criteria, a phase is done when **all** of the following are true:

1. The phase's features work end to end on the **deployed** environment.
2. Automated tests cover them (unit, integration, end-to-end for user journeys), and CI is green.
3. Every new or changed metric has a written definition in the glossary and a golden-dataset test.
4. The OpenAPI contract, tracking protocol, generated clients and fixtures are updated; there are no undocumented endpoints.
5. Database migrations run forward cleanly on a copy of the previous phase's data, and the previous release keeps working with the new schema.
6. The security checklist has been reviewed: authorization on every new endpoint, input validation, tenant-isolation tests extended, credentials checked against section 10.
7. New data stores or derived tables are included in the retention, deletion and backup lifecycle (section 9).
8. Monitoring covers new paths: errors reported, health checks, key metrics.
9. Accessibility is checked: keyboard navigation, screen-reader labels, axe with no serious violations on new or changed pages.
10. All strings are in the message catalogue.
11. User documentation and API documentation are updated.
12. The validation activities for the phase (section 14) are done, and their results are recorded.
13. A demo from a fresh account shows the usable outcome.

---

### Phase 0 — Foundations and contracts

| | |
| --- | --- |
| **Objective** | Prepare the repository and contracts for backend work, without building infrastructure Phase 1 does not need. |
| **Features** | No new user features. Mobile navigation; loading, empty and error states; 404 page. |
| **Backend** | Maven project for `services/backend` with module skeletons, health endpoint, module-boundary tests (Spring Modulith or ArchUnit), OpenAPI code generation in the build, Testcontainers setup. |
| **Frontend** | Move the prototype to `apps/web`; introduce the `src/lib/data/*` layer; generated types; MSW fixtures generated from the contract. Relabel the dashboard metrics (section 4.3). |
| **Contracts** | OpenAPI v0 for Phase 1 endpoints; tracking protocol v1 (section 7) including typed properties, limits, reason codes and `event_id`. |
| **Database / infrastructure** | `deploy/docker-compose.yml` for local development: PostgreSQL, ClickHouse, the identity provider (container), Mailpit. Flyway set up for both databases. No production infrastructure yet. |
| **Security / privacy** | Repository rulesets, secret scanning with push protection, dependency scanning, `SECURITY.md`. |
| **Testing** | CI: lint, typecheck, unit tests, build; Playwright smoke tests on every page; axe checks. |
| **Validation** | Interviews with 5–10 potential users (website owners and developers) about their current tools, the metrics they rely on and the developer-analytics idea (section 14). |
| **Dependencies** | None. |
| **Definition of done** | Common criteria (13.3), plus: clone → one command → the prototype runs on contract-generated fixtures; CI required on `main`; the decisions in section 0.2 and 21.1 are approved; ADRs 001–018 accepted. |
| **Usable outcome** | The same prototype on a foundation ready for backend development, with reviewed contracts. |

### Phase 1 — Core platform (first usable product)

| | |
| --- | --- |
| **Objective** | A real customer can sign up, add a site, install the script and see accurately defined core analytics, with data protected and recoverable. |
| **Features** | C1, C2, C3 (basic), C5 (MFA through the provider), C7 (ledger); T1, T2 (protocol and storage), T4 (storage), T6, T7 (basic); A1, A2, A3, A4 (count), A8 (country), A16 (Phase 1 glossary); D4 (reason codes), D12 (recorded); P1, P2, P3, P9 (deletions), P10 (processing description); E1 (single node). |
| **Backend** | One Spring Boot application. Modules: `ingest` (protocol validation, limits, abuse controls, enrichment, visitor hashing, recent `event_id` check, `EventWriter` with async inserts, reason codes), `identity` (OIDC resource server, profile mapping), `organizations`, `sites` (tracking keys, hostnames, timezone, one production environment), `stats` (query builder, Phase 1 metrics, `events_daily` rollup job), `usage` (metering job, reconciliation), `privacy` (salts, deletion lifecycle for sites and accounts, retention TTL), `audit`. Scheduled tasks with a database lock. |
| **Frontend** | Auth.js with the identity provider (BFF); onboarding (create site → copy snippet → verify first event); Dashboard, Websites, per-site settings, Settings → General, Billing & Usage (usage only), glossary tooltips; URL state; `SitesProvider` removed. |
| **Database / infrastructure** | PostgreSQL and ClickHouse tables from sections 8.1 and 8.2. One or two EU VMs, Docker Compose (optionally Coolify), reverse proxy with TLS and no IP logging, zero-downtime deploys, tracker script on a CDN, nightly backups to object storage in another location, deletion journal in object storage, managed identity provider, error tracking, uptime monitoring. |
| **Security / privacy** | Tenant-isolation test suite; credential tests (tracking keys cannot read data); trusted-proxy configuration for client IPs; IP-free logs, verified by test; CSP, HSTS, CSRF; payload and property limits; deletion lifecycle with verification; privacy method published, **legal assessment completed before public availability**. |
| **Testing** | Unit; integration with Testcontainers (ingest → ClickHouse, stats, auth); **golden-dataset tests for every Phase 1 metric**; delivery tests (duplicate retries, `503` when ClickHouse is stopped, no `202` without storage); deletion verification test; **ordering-key benchmark** (section 8.3); baseline load test to measure capacity; one timed backup restore. |
| **Validation** | Test the installation with developers who did not build the tracker; recruit early-access sites; start tracking activation measures (section 14). |
| **Dependencies** | Phase 0; identity provider decision. |
| **Definition of done** | Common criteria, plus: runs at a public URL with zero-downtime deploys; backup restored successfully and timed; legal assessment of the privacy method completed and its findings applied; installation, metric glossary and privacy documentation published. |
| **Usable outcome** | A free early-access analytics product that real websites can rely on, with honest numbers. This is the "early usable release". |

### Phase 2 — Complete analytics

| | |
| --- | --- |
| **Objective** | Deliver the full standard analytics experience on a defined session model. |
| **Features** | T3; A4 (live page), A5–A15, A8 (region and city), A16 (complete). |
| **Backend** | Session model (section 6.3) including the midnight carry-over; `sessions` job; dimension rollups; filters and segments in the query builder; comparisons; goals and conversions; funnels (an ordered walk over each visit's events); revenue reporting with reference rates and refunds; annotations; saved segments. |
| **Frontend** | Session metrics on the Dashboard; Reports (Overview, Acquisition, Engagement, Conversions); Goals; filter bar with click-to-filter; comparison toggle; funnel builder; annotations; live page; complete glossary. |
| **Database / infrastructure** | PostgreSQL: `goals`, `funnels`, `funnel_steps`, `annotations`, `saved_segments`, `reporting_currency`. ClickHouse: `sessions`, dimension rollups, `fx_rates` reference rates (a table read with an ASOF JOIN, section 8.5). Prometheus + Grafana in a light form. |
| **Security / privacy** | Allow-listed filters and operators only, parameterized; query cost limits; region/city precision documented. |
| **Testing** | Golden datasets for sessions (including midnight, DST and timezone-change cases), goals, funnels and revenue (multi-currency, refunds); performance tests on large synthetic datasets with recorded p95 values ([query budgets](../tools/benchmark/README.md#query-budgets)). |
| **Validation** | Ask early-access website owners whether the reports answer their questions; review which reports are used. |
| **Dependencies** | Phase 1. |
| **Definition of done** | Common criteria, plus: all session metrics are covered by golden tests, including the edge cases; performance regressions fail the benchmark job. |
| **Usable outcome** | A competitive standard web analytics product. |

### Phase 3 — Developer analytics platform

| | |
| --- | --- |
| **Objective** | Make Open Metrics the best tool for developers to instrument, validate and debug analytics events. |
| **Features** | T2 (validated), T5, T6 (environments), T8, T9; D1–D12. |
| **Backend** | `schemas` module (event definitions, typed properties, required properties, enums, versions); validation in ingest with modes off/warn/enforce per environment; diagnostics store with reason codes; secret API keys (`keys` module: scopes, rotation, hashing, usage); multiple environments with their own keys; server-side tracking; public Stats API with `stats:read` keys; Event Explorer feed (SSE, backed by short-interval polling of recent events per watched site); personal-data guard; "create schema from observed properties". |
| **Frontend** | Events and Event Explorer (with Rejected tab and enrichment details); Event Schemas; Playground; Environments; API keys; data-quality view (rejected, warned, duplicates); Send Test Event through the real pipeline. |
| **SDKs and tools** | `packages/tracker` (npm); `sdk-react`, `sdk-next`, `sdk-vue`, `sdk-node`; `openmetrics` CLI (`validate`, `send`, `pull-types`) generating TypeScript types from schemas. |
| **Database / infrastructure** | PostgreSQL: `event_definitions`, `event_property_definitions`, `api_keys`. ClickHouse: `ingest_diagnostics` (TTL 14 days). Benchmark of the ClickHouse `JSON` type versus typed maps. |
| **Security / privacy** | Secret keys hashed and shown once; scopes enforced; per-key limits; personal-data guard defaults to "warn"; diagnostics store only reason metadata and truncated payloads, with short retention and inclusion in the deletion lifecycle. |
| **Testing** | Validation rule tests; SDK contract tests against the protocol schema; SDK retry and duplicate tests; CLI tests; e2e: define a schema → send an invalid event → see the same reason code in the Explorer, the tracker console and the API response (the user journey `apps/web/journeys/rejection-feedback.spec.ts`, #127). |
| **Validation** | Prototype tests of schemas, Explorer and Playground with at least 5 developers **before** building the full UI, and again before release (section 14). |
| **Dependencies** | Phase 1. Goals on schema-defined custom events need Phase 2's goals model. |
| **Definition of done** | Common criteria, plus: rejection feedback appears within seconds in all three places (at most 10 seconds after ingest's answer, measured by that journey); SDKs published with documentation and examples; CLI released; developer validation results recorded. |
| **Usable outcome** | The differentiating developer experience. |

### Phase 4 — Privacy, data management and advanced reporting

| | |
| --- | --- |
| **Objective** | Give customers full control over their data, and reporting they can share. Reliable deletion and retention come before advanced reporting. |
| **Features** | T10, T11; P4–P8, P9 (data actions); then A17, A18, A19. |
| **Backend** | PostgreSQL-backed job runner; per-site retention enforcement job (section 9.1); granular deletion requests (environment, date range, event, property) through the lifecycle; exports (CSV/Parquet) to object storage with signed, expiring links and a lifecycle rule; imports (GA4, CSV) through staging tables; report builder; scheduled reports; shared dashboard links; audit log for data actions. |
| **Frontend** | Settings → Privacy (complete); data management (exports, imports, deletion requests with status and completion time); Reports → Custom; scheduling; public dashboard pages; audit log page. |
| **Database / infrastructure** | PostgreSQL tables from section 8.1; object storage for exports; transactional email. |
| **Security / privacy** | Deletions verified and audited; export links expire; shared links revocable and optionally password-protected; imports validated and limited. |
| **Testing** | Retention enforcement tests (lowering and raising retention); granular deletion verification across all derived tables; restore drill including re-applying the deletion journal; export round-trip integrity; import mapping tests; report-builder golden tests. |
| **Validation** | Review data-management needs with privacy-sensitive prospects; usability tests of the report builder. |
| **Dependencies** | Phase 1 (lifecycle foundation); Phase 2 (stable model for the report builder); Phase 3 schemas, for exports that include them. |
| **Definition of done** | Common criteria, plus: the deletion and retention guarantees (section 9) are documented and verified by tests and one restore drill. |
| **Usable outcome** | A product privacy-sensitive organizations can trust with their data, with reporting for stakeholders. |

### Phase 5 — Commercial SaaS platform

| | |
| --- | --- |
| **Objective** | Operate Open Metrics as a paid cloud service, operationally and legally ready. |
| **Features** | C3 (guided), C4, C5 (enforcement options), C6, C7 (limits), C8–C11; P9 (team actions), P10 (complete). |
| **Backend** | `billing` (Stripe Checkout, Customer Portal, idempotent webhooks, tax); usage periods on the ledger; entitlements; quota enforcement; `notifications`; teams and invitations (through `IdentityProviderAdmin`); `admin` API. |
| **Frontend** | Billing & Usage (complete); Settings → Team and Notifications; organization switcher; notification centre; guided onboarding per framework; `apps/admin`; German translation. |
| **Business** | Marketing site and pricing; documentation site; status page; terms, privacy policy and DPA **reviewed by counsel**; support process; email deliverability (SPF, DKIM, DMARC). |
| **Database / infrastructure** | PostgreSQL billing tables; managed or HA PostgreSQL with point-in-time recovery; OpenTofu for production. |
| **Security / privacy** | Payment data only at Stripe; role-based access tests; staff access with MFA, time limits and audit; support access needs customer consent; external penetration test before launch. |
| **Operations** | The operational baseline (section 17) is met and rehearsed: restore drill, incident runbooks, on-call expectations for one developer documented honestly. |
| **Testing** | Stripe test clocks for the subscription lifecycle; ledger-to-invoice tests (rejected, duplicate, deleted and late events; plan changes); quota tests; e2e sign up → trial → paid → downgrade. |
| **Accessibility** | Main journeys (sign-up, onboarding, dashboard, reports, billing, settings) audited against WCAG 2.2 AA; findings fixed. |
| **Validation** | Pricing and willingness-to-pay interviews before the price list is final; conversion from early access to paid measured. |
| **Dependencies** | Phase 1 (ledger), Phase 4 (job runner, deletion lifecycle, email). |
| **Definition of done** | Common criteria, plus: self-service sign-up, trial, payment, invoice and plan management work without help; legal documents approved; penetration test findings fixed; accessibility audit findings fixed; support and incident processes documented and rehearsed. |
| **Usable outcome** | **Commercial launch.** |

### Phase 6 — Production and scale

| | |
| --- | --- |
| **Objective** | Run reliably at growing scale, with stronger delivery guarantees, using the simplest infrastructure that meets measured needs. |
| **Features** | E1 (high availability), T7 (advanced bot filtering). No major user-facing changes. |
| **Backend** | Separate roles (app, ingest, worker) as triggered; Valkey for state shared across instances; Redpanda behind `EventWriter` if its trigger is reached; graceful degradation. |
| **Infrastructure** | ClickHouse replication or a managed service; HA PostgreSQL; load balancer across several instances; Kubernetes only if simpler options are insufficient; WAF and DDoS protection; full observability; SLOs and error budgets; cost per tenant. |
| **Security** | Network policies, secret management, image signing and verification, regular penetration tests. |
| **Testing** | Load tests at defined targets; failure tests (stop a ClickHouse node, kill an instance) confirming the new delivery guarantee; disaster-recovery drill. |
| **Validation** | Reliability and latency measured against what customers experience; churn and support data reviewed. |
| **Dependencies** | Real load and reliability data from Phases 1–5. |
| **Definition of done** | SLOs defined and met over an agreed observation period; delivery guarantees updated and tested (section 7.3); RTO and RPO verified by a drill; runbooks for every alert. |
| **Usable outcome** | A reliable service that grows with customers. |

### Phase 7 — Self-hosted and enterprise edition

| | |
| --- | --- |
| **Objective** | Offer a supported self-hosted edition and meet enterprise requirements. |
| **Features** | E2–E7; P9 (export and streaming). |
| **Backend** | Licence and entitlement handling for self-hosted installs (per the licence decision); per-organization SSO through the identity provider; SCIM; custom roles and per-site permissions; audit export and streaming; IP allow-listing; optional, opt-in anonymous installation telemetry. |
| **Infrastructure** | Self-hosted Compose bundle (with a bundled self-hostable identity provider or the customer's own OIDC provider); Helm chart with small/medium/large profiles; configuration reference; upgrade path and tested migrations between releases; backup and restore guide. |
| **Business** | Enterprise plan; SLAs; security documentation pack; dedicated-instance offering; support terms for self-hosters; ISO/IEC 27001 or BSI C5 readiness work. |
| **Testing** | Upgrade tests from the previous self-hosted release; installation tests on clean machines and clusters; SSO and SCIM tests with common providers. |
| **Validation** | Self-hosting demand confirmed before the full edition is built (section 14). |
| **Dependencies** | Phase 5 (entitlements, admin); Phase 6 (Helm, IaC) where used. |
| **Definition of done** | A new self-hoster can install, configure, upgrade, back up and restore using only the docs; an enterprise customer can connect SSO and SCIM without our help; support expectations are published. |
| **Usable outcome** | Self-hosted and enterprise sales are possible. |

### Phase 8 — Ecosystem and product maturity

| | |
| --- | --- |
| **Objective** | Extend reach and depth based on customer feedback. |
| **Features** | A20; D13, D14; E8, E9, E11; C11 (more languages). |
| **Scope rule** | Each item is justified by customer demand or strategic value, prioritized in a public roadmap, and delivered with the same definition of done. |
| **Usable outcome** | The complete product target, followed by continuous improvement. |

---

## 14. Product validation

The roadmap is checked against real users throughout, not only at launch.

### 14.1 Validation activities by phase

| Phase | What is validated | How | Decision it informs |
| --- | --- | --- | --- |
| 0 | Problems, current tools, must-have metrics, interest in developer analytics | 5–10 interviews with website owners, marketers and developers | Phase 1 scope; metric labels; priority of Phase 2 vs Phase 3 |
| 1 | Installation and onboarding | Observed installs by developers who did not build the tracker; time to first event | Tracker API, docs, onboarding |
| 1 | Accuracy and trust | Side-by-side comparison with an existing tool on volunteer sites; explanation of differences | Glossary, methods page |
| 2 | Usefulness of reports | Early-access interviews; which reports and filters are used | Phase 2 priorities, report builder scope |
| 3 | Developer experience | Prototype tests of schemas, Explorer and Playground with at least 5 developers before full build; a second round before release | Scope and UX of Phase 3 |
| 3 | Schema validation in practice | Pilot teams using enforce mode on staging | Defaults for validation modes |
| 5 | Pricing and willingness to pay | Interviews and early-access conversion offers | Plans, limits, free tier |
| 7 | Self-hosting demand | Waitlist, inbound requests, interviews with privacy-sensitive organizations | Whether and when to build the supported edition; feature parity |
| 8 | Ecosystem priorities | Public roadmap votes, support requests | Phase 8 order |

Guides, anonymised findings and the decisions they inform are recorded per phase in [docs/validation](validation/README.md).

### 14.2 Product measures

Measured with Open Metrics itself where possible (our own site and dashboard). Product-usage events from the dashboard follow the same privacy rules as customer data.

| Measure | Definition |
| --- | --- |
| Activation rate | Sites with a first accepted event within 24 hours of creation |
| Time to first event | From site creation to first accepted event |
| Installation success | Share of new sites that receive events on 3 or more days in their first 2 weeks |
| Weekly active sites | Sites with accepted events and at least one dashboard visit in the week |
| Ingestion reliability | Share of requests answered with `503`, duplicate rate, rejection rate by reason |
| Developer feature adoption | Sites with schemas, sites using enforce mode, Explorer sessions |
| Retention | Sites still active after 4 and 12 weeks |
| Feedback | Support topics and interview findings, recorded per phase |

---

## 15. Security and privacy

### 15.1 Foundations (from Phase 1, never deferred)

- **Authentication:** OIDC through the identity provider; BFF session in an encrypted HTTP-only cookie; access tokens validated for issuer and audience.
- **Authorization:** every request authorized before data access; tenant and site IDs come from the authorization result; a tenant-isolation test suite covers every endpoint; tracking keys can never read data.
- **Input validation:** OpenAPI validation; the tracking-protocol limits in section 7.2; parameterized queries only.
- **Abuse protection:** section 7.7.
- **Data integrity:** `event_id`, deduplicated counting, transactions for multi-step changes, forward-compatible migrations, backups with tested restore, the usage ledger.
- **Privacy:** no cookies; no stored IPs; salts deleted; default retention; the deletion lifecycle; data minimization (query strings removed except UTM parameters; country-level location only in Phase 1).
- **Secrets:** never in Git; environment-specific secret storage; rotation; push protection.
- **Web security:** CSP ([ADR 020](adr/020-content-security-policy.md)), HSTS, secure cookies, CSRF protection, dependency and container scanning, and an OWASP ZAP baseline scan of the web image and of staging.

### 15.2 IP addresses, proxy headers and logs

- **Trusted proxies only:** the backend reads the client IP from `X-Forwarded-For` only when the request comes from a configured trusted proxy address range, and takes the right-most untrusted address. Otherwise it uses the connection address. This prevents clients from spoofing their IP to evade rate limits.
- **First-party proxies (T8):** a customer's own proxy is not one of ours, so its `X-Forwarded-For` is not trusted by the rule above (our reverse proxy replaces it), and all its visitors arrive with the proxy's address. A proxy that sends a secret API key with `events:write` in `X-OM-Proxy-Key` is trusted to name the visitor in `X-OM-Client-IP`: ingest then takes that address as the client, for rate limiting, GeoIP and hashing. Without a valid key the header is ignored. The key only identifies the proxy; it never comes from a browser (CORS does not allow the header).
- **Where an IP exists:** the CDN (script requests only) and the reverse proxy see client IPs as part of the network connection. Both are configured not to log them, and the CDN is listed as a sub-processor. The backend keeps the IP in memory for GeoIP lookup, hashing and rate limiting, and discards it.
- **Logs:** reverse proxy access logs disabled or without the client address; backend access logs disabled for `/t/`; the application log pattern contains no remote address; error tracking configured not to send default personal data and to scrub IPs and headers; the dashboard's browser errors reach it only through the web server (`POST /client-errors`), never from the browser itself.
- **Verification:** an automated test sends traffic with known IPs and checks that none appear in ClickHouse, PostgreSQL, application logs, proxy logs or captured error reports.

### 15.3 Added in later phases

| Phase | Additions |
| --- | --- |
| 3 | Secret API key scopes, rotation, per-key limits; personal-data guard |
| 4 | Audit log for data actions; signed expiring export links; revocable shared dashboards |
| 5 | MFA enforcement options, session management, staff access controls and audit, customer-consented support access, external penetration test (review: [security-review.md](security-review.md)) |
| 6 | Network policies, image signing, WAF/DDoS protection, regular penetration tests |
| 7 | SSO, SCIM, custom roles, per-site permissions, IP allow-listing, audit streaming |

### 15.4 Legal position

Open Metrics is **designed to minimize personal data**. The documentation will describe exactly what is processed, for how long and why. It will **not** claim that the data is anonymous, that the product is "GDPR compliant" as a blanket statement, or that consent is never required. Customers remain responsible for their own legal assessment.

A **legal assessment** of the visitor-identification method, default settings and customer-facing statements is a **Phase 1 exit criterion**, before public availability. Terms, privacy policy and DPA are reviewed by counsel before the commercial launch (Phase 5). Any later change to identification (for example a longer salt window) requires a new assessment.


**Accepting the terms (Phase 5, #401).** Users accept the current version of the terms of service (with the privacy policy and DPA they refer to) after sign-up and whenever it changes. The version is configuration (`openmetrics.terms.version`); `Terms` in the identity module stores who accepted which version when (`terms_acceptances`), `getMe` reports it, `acceptTerms` records it, and `Authorization` refuses the organization's operations with `403 terms_not_accepted` until then, in the same place and with the same exceptions as `mfa_required`. Unset, nothing is asked. Details: [legal/README.md](legal/README.md).
---

## 16. Testing and quality

| Level | Tools | Phase introduced |
| --- | --- | --- |
| Unit | Vitest, JUnit 5 | 0 |
| Component | Testing Library | 0 |
| End-to-end | Playwright: smoke tests against the production build with the contract fixtures (MSW); journeys against the Compose stack | 0 (smoke), 1 (journeys) |
| Integration | Testcontainers (PostgreSQL, ClickHouse, identity provider; later Valkey and Redpanda) | 1 |
| Module boundaries | Spring Modulith or ArchUnit | 0 |
| Tenant isolation and credentials | Generated test per endpoint: another tenant's token and any tracking key must be refused | 1 |
| Privacy assertions | No IPs in stored data, logs or error reports; salts deleted after expiry | 1 |
| **Golden datasets** | Every metric, including midnight, timezone-change and DST cases (Phase 2), revenue and refunds | 1 (Phase 1 metrics), 2 (all) |
| Delivery guarantees | No `202` without storage; `503` when ClickHouse is down; retry deduplication; partial batch acceptance | 1 |
| Deletion and retention | Data gone from every table after a request; retention changes applied; journal replay after restore | 1, 4 |
| Usage ledger | Rejected, duplicate, bot, deleted and late events counted correctly | 1, 5 |
| Performance | Ordering-key benchmark; synthetic large datasets; k6 load tests | 1 (baseline), 2 (budgets), 6 (scale) |
| Contract | OpenAPI and protocol validation; generated clients compile; SDK contract tests | 0, 3 |
| Migration | Upgrade from the previous release's schema and data | 1 (cloud), 7 (self-hosted) |
| Security | CodeQL, dependency and image scanning, OWASP ZAP baseline, penetration tests | 0, 1, 5 |
| Accessibility | axe-core in Playwright; manual keyboard and screen-reader checks; WCAG 2.2 AA audit of main journeys | 0, 5 (audit) |
| Billing | Stripe test clocks | 5 |
| Resilience | Node and dependency failure tests, DR drill | 6 |

---

## 17. Operations and reliability

| Capability | Baseline (Phase 1; must be met again before charging in Phase 5) | Mature (Phase 6+) |
| --- | --- | --- |
| Deployment | Docker Compose / Coolify on EU VMs; **zero-downtime deploys**; deploy from CI on tagged release | Several instances behind a load balancer; Kubernetes only if justified |
| Backups | Nightly PostgreSQL and ClickHouse backups to another location; deletion journal; timed restore test | Point-in-time recovery; replication; scheduled DR drills |
| Monitoring | Uptime checks, health endpoints, error tracking, structured logs, alerts on `503` rate, rejection rate, duplicate rate, ledger deviation, disk usage | Full metrics, logs and traces; SLO dashboards; error budgets |
| Incidents | Runbook, severity levels; status page (from Phase 5); one developer's availability stated honestly in support terms | On-call rotation when the team grows, post-mortems |
| Capacity | Baseline load test; resource alerts | Autoscaling, cost per tenant |
| Security operations | Renovate patch process; scanning in CI | Regular penetration tests, WAF |

Reliability targets (SLOs) are set from measured data at the end of Phase 1. They are promised to customers only from Phase 5 (standard plans) and Phase 7 (enterprise SLAs), and only at levels the current infrastructure can meet.

---

## 18. Cloud and self-hosted editions

- **One codebase, the same images.** The cloud service and the self-hosted edition run the same `web` and `backend` images. Differences are limited to **configuration** (environment variables), **deployment profiles** (Compose or Helm, which components are bundled), **entitlements and licensing** (which features are enabled), and **integrations** (for example Stripe only in the cloud).
- **No cloud-only forks of core features.** Cloud-specific operations (billing, admin console) are separate modules that are disabled in self-hosted installs, not changes to core analytics.
- **Identity:** self-hosted installs use a bundled self-hostable identity provider or the customer's own OIDC provider. This works because the application depends only on standard OIDC (section 5.6).
- **The Phase 1 Compose deployment is not a supported self-hosted product.** People can try it from source, but a **supported** edition (Phase 7) needs documented installation, configuration, upgrades, backup and restore, security guidance and stated support expectations.
- **Feature parity** between editions is a business decision (section 21).

---

## 19. GitHub organization and delivery workflow

### 19.1 Organization

Create a dedicated organization (for example `open-metrics`; check availability) and transfer the existing repository into it. With one developer, start with **as few repositories as possible**.

| Repository | Visibility | Created in | Contents |
| --- | --- | --- | --- |
| `openmetrics` | Public | Phase 0 | Product monorepo |
| `.github` | Public | Phase 0 | Organization profile, community health files, reusable workflows |
| `infrastructure` | **Private** | Not created | Deployment configuration, OpenTofu and runbooks live in the product monorepo (`deploy/`, `infra/tofu`, `docs/`, #399); environment files stay on the server and in the password manager |
| `website` | Public | Not created | The marketing site, pricing and legal pages: a website was built in the product monorepo (#398) and removed by the owner's decision; a new one follows after the application (issues.md, entry 101) |
| `helm-charts` | Public | Phase 7 | Helm charts as OCI artifacts |
| `openmetrics-java`, `openmetrics-python`, … | Public | Phase 8 | Non-JavaScript SDKs |
| `openmetrics-wordpress` | Public | Phase 8 | WordPress plugin |

### 19.2 Monorepo layout

```
openmetrics/
├── apps/
│   ├── web/            # Next.js dashboard (current prototype)
│   ├── admin/          # Internal admin console (Phase 5)
│   └── docs/           # Documentation site (Phase 3–5)
├── services/
│   └── backend/        # Spring Boot modular monolith (roles: all, app, ingest, worker)
├── packages/
│   ├── tracker/        # Browser script
│   ├── api-client/     # Generated TypeScript client and types
│   ├── sdk-react/  sdk-next/  sdk-vue/  sdk-node/   # Phase 3
│   └── cli/            # openmetrics CLI (Phase 3)
├── contracts/
│   ├── openapi.yaml
│   └── tracking-protocol.schema.json
├── db/
│   ├── postgres/       # Flyway migrations
│   └── clickhouse/     # Flyway migrations
├── deploy/
│   ├── docker-compose.yml          # Local development
│   └── docker-compose.prod.yml     # Cloud single-node deployment
├── tools/              # Generators, seeders, benchmarks, load tests
├── docs/
│   ├── ARCHITECTURE.md
│   ├── metrics.md      # Metric glossary (source for in-product tooltips)
│   └── adr/
└── package.json  pnpm-workspace.yaml  turbo.json
```

### 19.3 Workflow

- **Trunk-based development** with short-lived branches and pull requests, even when working alone; CI must pass before merge.
- **Rulesets on `main`:** pull request required, required status checks, linear history, squash merge, no force pushes. Required reviews and CODEOWNERS when contributors join.
- **Conventional Commits** and **release-please** for versions and changelogs; images tagged with version and commit SHA; since #399 every published image has a CycloneDX SBOM and signed provenance and SBOM attestations, which staging verifies before deploying ([supply-chain.md](supply-chain.md)).
- **Planning:** GitHub Issues with labels (`type:*`, `area:*`, `phase:*`), one GitHub Projects board, a milestone per phase. Each phase is broken into **vertical slices**: small, end-to-end, deployable changes. Phase 0 is the first set of issues once this document is approved.
- **Working with AI coding assistants:** every slice starts from the contract and an issue with acceptance criteria. Generated code goes through the same tests, review checklist and security checks as hand-written code. ADRs record decisions so that context does not depend on chat history.

### 19.4 CI/CD

```mermaid
flowchart LR
    PR[Pull request] --> Q[Lint, typecheck, unit, boundary tests]
    Q --> IT[Integration tests, Testcontainers]
    IT --> E2E[Playwright e2e + axe, user journeys on the full stack]
    E2E --> S[Security scans]
    S --> M[Merge to main]
    M --> IMG[Build images, push to GHCR]
    IMG --> STG[Deploy to staging]
    STG --> SMK[Smoke, golden-metric and delivery checks]
    SMK -->|Tag release| PRD[Zero-downtime deploy to production]
```

Path filters keep frontend-only changes from building the backend, and the reverse. The user journeys (`pnpm test:journeys`) run the web app, the backend and the Compose stack together, so they run for changes to any of them. Cloud credentials use GitHub OIDC where the provider supports it.

---

## 20. Dependencies, risks and architecture decisions

### 20.1 Key dependencies

| Capability | Depends on |
| --- | --- |
| Any metric shown to customers | Its definition in the glossary and a golden-dataset test |
| Session metrics | Session model with midnight, timezone and DST handling (Phase 2) |
| Schema validation and type generation | Typed protocol and storage from Phase 1; schema registry (Phase 3) |
| Billing and quotas | Usage ledger (Phase 1), entitlements, job runner (Phase 4) |
| Granular deletion and per-site retention | Deletion lifecycle (Phase 1), job runner (Phase 4), every derived table registered in the lifecycle |
| Custom report builder | Stable dimensions, metrics and rollups (Phase 2) |
| Public Stats API | Secret API keys with scopes (Phase 3) |
| Stronger delivery guarantees | Replication or Redpanda (Phase 6) |
| Several ingest instances | Shared state in Valkey, or routing by site |
| Supported self-hosted edition | Same images, deployment profiles, upgrade tests, bundled identity option |
| Enterprise SSO and SCIM | Identity provider capabilities; custom roles model |

### 20.2 Risks

| Risk | Impact | Mitigation |
| --- | --- | --- |
| One developer carries everything | Slow progress, burnout, knowledge in one head | One backend deployment, managed identity provider, strict phase scope, automation, ADRs, vertical slices |
| Metrics misunderstood or inconsistent | Loss of trust | Glossary, labels that match definitions, golden-dataset tests, published method |
| Multi-day visitor numbers seen as "wrong" compared with other tools | Customer confusion | Clear labels and glossary; comparison guide; validation in Phase 1 |
| Event loss on ClickHouse host or disk failure before Phase 6 | Missing data up to the backup point | Honest guarantee; nightly backups with tested restore; more frequent incrementals or managed ClickHouse if needed; replication when triggered |
| Events lost during deploys | Gaps in data | Zero-downtime deploys from Phase 1 |
| Fake traffic injected with public keys | Polluted data, cost | Abuse controls, quotas, spike detection, range deletion |
| ClickHouse ordering key wrong for real workloads | Slow queries; costly migration | Benchmark before fixing; projections and rollups; migration runbook |
| Deletion incomplete in derived data or backups | Broken privacy promise | Deletion lifecycle with per-store tasks, verification, journal replay after restores |
| Billing disputes | Revenue loss, trust | Immutable usage ledger, reconciliation, clear billable-event rules |
| Identity provider pricing or availability changes | Cost or outage | Standard OIDC; profile mapping in our database; documented migration path |
| Legal challenge to privacy statements | Reputation, liability | No unsupported claims; legal assessment before public availability |
| Building developer features nobody uses | Wasted effort on the main differentiator | Developer validation before and during Phase 3 |
| Two languages (Java and TypeScript) | Context switching | Contract-first generation; clear boundaries |
| Scope creep | Nothing finished | Definitions of done; feature inventory with phase IDs |

### 20.3 Architecture decision records

| ADR | Decision | Status |
| --- | --- | --- |
| [001](adr/001-monorepo.md) | Monorepo for the product; few additional repositories, created when needed | Accepted |
| [002](adr/002-nextjs-bff.md) | Next.js BFF; the browser never holds API tokens | Accepted |
| [003](adr/003-spring-boot-modular-monolith.md) | Java 25 + Spring Boot; **one modular monolith with roles (all, app, ingest, worker)**; ingestion extractable | Accepted |
| [004](adr/004-clickhouse-and-postgresql.md) | ClickHouse for analytics, PostgreSQL for transactional data | Accepted |
| [005](adr/005-eventwriter-boundary.md) | `EventWriter` boundary; direct asynchronous inserts with acknowledgement; Redpanda when triggered | Accepted |
| [006](adr/006-abstractions-around-real-responsibilities.md) | Abstractions only around real responsibilities (event storage, jobs, modules, identity admin); no speculative infrastructure interfaces | Accepted |
| [007](adr/007-contract-first.md) | Contract-first: OpenAPI and tracking protocol; generated clients, server interfaces and fixtures | Accepted |
| [008](adr/008-visitor-identification.md) | Visitor identification with per-site, per-local-date salts; IPs never stored; metric definitions per section 6 | Accepted |
| [009](adr/009-typed-property-maps.md) | Typed property storage in typed maps; the `JSON` type benchmarked before Phase 3 and rejected | Accepted |
| [010](adr/010-identity-provider.md) | Identity provider: managed Zitadel, Keycloak as fallback; standard OIDC; application profile mapped to issuer and subject | Accepted |
| [011](adr/011-docker-compose-zero-downtime.md) | Docker Compose on Hetzner (no Coolify, decision 7 in section 21.1) with zero-downtime deploys; Kubernetes only when triggered. Amended: staging runs on Coolify ([staging.md](staging.md)) | Accepted |
| [012](adr/012-scheduled-tasks-with-database-lock.md) | Scheduled tasks with a database lock first; PostgreSQL-backed job runner in Phase 4; no broker for jobs | Accepted |
| [013](adr/013-problem-details-reason-codes.md) | Problem-details reason codes shared by all APIs and diagnostics | Accepted |
| [014](adr/014-delivery-guarantees.md) | Delivery guarantees as defined in section 7 (accepted = stored; `503` otherwise; no exactly-once claim) | Accepted |
| [015](adr/015-deletion-lifecycle-and-retention.md) | Deletion lifecycle and retention enforcement per section 9 | Accepted |
| [016](adr/016-usage-ledger.md) | Usage ledger as the only basis for billing | Accepted |
| [017](adr/017-api-surfaces-and-credentials.md) | API surfaces and credential types per section 10 | Accepted |
| [018](adr/018-delivery-workflow.md) | Trunk-based development, Conventional Commits, release-please, per-phase definition of done | Accepted |
| [019](adr/019-clickhouse-ordering-key.md) | ClickHouse ordering key: the hypothesis of section 8.3, confirmed by the Phase 1 benchmark | Accepted |
| [020](adr/020-content-security-policy.md) | Content Security Policy without nonces while pages are partially prerendered | Accepted |

---

## 21. Remaining decisions and open questions

### 21.1 Decisions that need approval (before Phase 1 implementation)

Decisions 1–7 were approved on 13 December 2026 (issue #1).

| # | Decision | Recommendation | Outcome |
| --- | --- | --- | --- |
| 1 | Meaning of "Visitors" and the dashboard labels | Section 0.2 | **Approved** as recommended |
| 2 | Meaning of "accepted" and the Phase 1 delivery guarantee | Section 0.2 | **Approved** as recommended |
| 3 | One Spring Boot application with extractable ingestion | Section 0.2 | **Approved** as recommended |
| 4 | Identity provider | Managed Zitadel, after checking pricing, EU hosting, licence and SCIM/SSO features; Keycloak as fallback | **Approved: managed Zitadel**, on condition that EU data residency on the chosen plan and current pricing are confirmed on zitadel.com before sign-up. If either fails, fall back to Keycloak. SCIM maturity is re-checked before Phase 7. |
| 5 | Default retention period for the cloud service | Choose a value that suits most customers and keeps storage cost predictable, for example 24 months; per-site values from Phase 4 | **Approved: 24 months** |
| 6 | Deletion guarantee wording | Invisible immediately; removed from live systems within 7 days; removed from backups within the 30-day backup retention | **Approved** as recommended |
| 7 | Hosting provider and whether to use Coolify | An EU provider with S3-compatible storage in a second location; Coolify only if its deploy and zero-downtime features save more time than they cost | **Approved: Hetzner** (VM in Germany; backups to Hetzner Object Storage in a second location, e.g. Helsinki). **No Coolify** in production: plain Docker Compose with a zero-downtime deploy script run from CI. Staging runs on Coolify ([ADR 011](adr/011-docker-compose-zero-downtime.md), amendment). |
| 8 | Whether non-production environments count as billable events (needed by Phase 3, decided before Phase 5) | Counted separately, with their own smaller allowance | **Decided on 29 December 2026 ([ADR 022](adr/022-plans-limits-and-prices.md)):** only production events are billed; other environments are counted separately against a tenth of the plan's allowance, included in the price, with the same soft limit, grace period and hard limit |

### 21.2 Product and business questions

1. **Licence and edition model:** stay fully open source (EPL-2.0 today, or AGPL-3.0) or open core. This decides what Phase 7 sells and how entitlements work.
2. **Pricing model:** events per month, sites, seats, features, or a combination. Decided in [ADR 022](adr/022-plans-limits-and-prices.md): monthly production events, with members, API keys, shared links and required two-factor sign-in growing with the plan; sites unlimited.
3. **Free tier:** a permanent free tier, or trials only. Decided in [ADR 022](adr/022-plans-limits-and-prices.md): a permanent Free plan (10,000 events a month), and a 14-day trial of the paid plans.
4. **Self-hosted feature parity:** which capabilities the self-hosted edition includes.
5. **Mobile-app analytics:** stay out of scope, or plan after Phase 8.
6. **Early usable release scope:** if a near-term date is kept, which Phase 1 features are in the first cut, given that foundations, metric correctness and the legal assessment are not negotiable.

### 21.3 Technical questions (can be settled through ADRs during implementation)

7. Final ClickHouse ordering key (after the benchmark).
8. Typed maps or the ClickHouse `JSON` type for properties (benchmark before Phase 3). Settled: typed maps (ADR 009, benchmark of #109).
9. Whether to enable `fsync_after_insert`, and how often to run incremental ClickHouse backups, based on measured cost.
10. Whether a longer, opt-in visitor-identification window should be offered (requires legal assessment).
11. Whether to null `visitor_id` in raw events after N days.
12. Managed or self-run PostgreSQL and ClickHouse for the cloud service.
13. Whether the Event Explorer feed can stay on short-interval polling until Valkey or Redpanda is introduced.
14. ClickHouse deletions at scale: batched mutations, lightweight deletes, or separate tables for very large customers.

### 21.4 Legal questions

15. Legal assessment of the visitor-identification method, default settings and consent position in the main target markets (required before public availability).
16. Retention obligations for billing records (the usage ledger) versus deletion requests.
