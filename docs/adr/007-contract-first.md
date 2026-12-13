# 007. Contract-first APIs: OpenAPI and the tracking protocol

- **Status:** Accepted
- **Date:** 2026-12-13
- **Related:** [ARCHITECTURE.md](../ARCHITECTURE.md) sections 1.1 (principle 5) and 10.3; [contracts/README.md](../../contracts/README.md); issue #27

## Context

The backend, the dashboard, the browser tracker, later SDKs, the CLI and the documentation all speak the same APIs. If each side defines the API in its own code, they drift: field names, error formats and limits diverge, and the mismatch is found by users. The dashboard prototype's mock data was shaped by the UI, not by an agreed interface.

Developer analytics is a core differentiator, so the tracking protocol and its validation rules must be precise and publishable.

## Decision

- The **contracts in `contracts/` are the source of truth**:
  - `openapi.yaml` (OpenAPI 3.1) for the Management, Stats and Admin APIs;
  - `tracking-protocol.schema.json` (JSON Schema) for the Tracking API (`/t/v1`), with limits JSON Schema cannot express under `x-limits`;
  - `reason-codes.yaml` and `problem-details.schema.json` for RFC 9457 errors shared by all APIs.
- A change to an API **starts with the contract**, in the same pull request as the code ([ADR 001](001-monorepo.md)).
- Code is **generated** from the contracts, never written by hand in parallel:
  - Spring interfaces and models for the backend (OpenAPI Generator in the Maven build); controllers implement them, so a contract change that breaks the backend fails compilation;
  - TypeScript types and client in `packages/api-client` for the web app and JavaScript SDKs;
  - MSW handlers and fixtures from the contract examples for development and tests;
  - later, the API reference for the documentation site.
- The contracts are **checked in CI**: Redocly lint with a strict ruleset, schema compilation, every example validated, every reason code covered by an example, and conventions per operation (authentication, error responses, request IDs, idempotency keys).

## Consequences

- Backend, frontend and SDKs cannot silently disagree; drift shows up as a compile error, a type error or a failing contract check.
- The prototype and the backend can be built in parallel against the same fixtures.
- Every API change costs a contract edit first, and generators constrain some code shapes (for example the mappings needed for problem details).
- Generator versions are pinned and upgraded deliberately, because their output is part of the build.
- Published versions follow the deprecation rule in section 10.3 (at least 12 months of support after a successor).
