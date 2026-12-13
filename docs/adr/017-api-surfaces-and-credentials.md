# 017. Four API surfaces and separate credential types

- **Status:** Accepted
- **Date:** 2026-12-13
- **Related:** [ARCHITECTURE.md](../ARCHITECTURE.md) sections 0.1 (changes 7 and 11), 10 and 15; issue #29

## Context

Open Metrics receives events from public web pages, serves its own dashboard, will offer a public Stats API and needs internal tools for staff. These callers have different trust levels: a browser tracking key is visible in every page's source, a user session belongs to a person with roles, a secret API key belongs to a server, and staff act across customers.

Earlier drafts mixed paths (`/api/event` and `/api/v1/events`) and listed the Stats API as public before API keys existed. If credentials blur, a copied tracking key could read a customer's analytics.

## Decision

**Four API surfaces**, each with its own path, authentication, authorization, limits and versioning:

| Surface | Path | Authentication | Versioning |
| --- | --- | --- | --- |
| Tracking API | `/t/v1/events` | Public tracking key (browsers); secret API key with `events:write` (servers, Phase 3) | `/t/v1`, tied to the protocol schema |
| Management API | `/api/v1/...` | User session through the BFF; management-scoped secret keys later | `/api/v1` |
| Stats API | `/api/v1/sites/{site_id}/stats/...`, `GET /api/v1/events` | User session; secret key with `stats:read` from Phase 3, when it becomes public | `/api/v1` |
| Admin API | `/internal/admin/v1/...` | Staff identity with MFA, separate OIDC client | Internal |

- **Writing events lives only under `/t/v1`; reading lives only under `/api/v1`.** The `/t/` prefix lets the reverse proxy route ingestion separately ([ADR 003](003-spring-boot-modular-monolith.md)).
- The **Admin API** runs on a separate port that the public reverse proxy does not route; every call is audited.

**Credential types** (section 10.2):

| Credential | Secret? | Can read analytics? | Storage |
| --- | --- | --- | --- |
| Public tracking key `om_pk_...` | No | **Never** | Plain in PostgreSQL |
| Secret API key `om_sk_...` (Phase 3) | Yes | Only with `stats:read`, for its organization's sites | SHA-256 hash; shown once; prefix stored |
| User access token (OIDC) | Yes | Per memberships and roles | Never in the browser ([ADR 002](002-nextjs-bff.md)) |
| Shared dashboard link (Phase 4) | Yes | Read-only, one site and its shared views | Hashed token |

**Authorization rules:**

- Every request is authorized **before** data access; the `site_id` used in queries comes from the authorization result, never directly from the request.
- Roles and memberships live in PostgreSQL ([ADR 010](010-identity-provider.md)); every operation in `contracts/openapi.yaml` states its required role (`x-required-role`).
- Hostname and Origin checks for browser keys are **abuse controls, not authentication** (section 7.7).
- A **tenant-isolation test suite** covers every endpoint, and a test checks that every Stats and Management endpoint refuses public tracking keys.

## Consequences

- A leaked or copied tracking key can at worst send fake events (limited by abuse controls and quotas); it can never read data.
- Each surface can get its own rate limits, documentation and deprecation policy (at least 12 months after a successor, section 10.3).
- Every new endpoint must be placed on one surface, declare its role and be added to the tenant-isolation suite; the pull request checklist asks for it.
- Secret API keys and the public Stats API wait for Phase 3; until then, reading data requires a signed-in user.
