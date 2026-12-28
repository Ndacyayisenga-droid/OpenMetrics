# contracts

The source of truth for every API:

- [`openapi.yaml`](openapi.yaml): Management and Stats APIs (OpenAPI 3.1). Version 0 holds the Phase 1 endpoints: identity, organizations, sites, stats, usage and deletion requests. Its introduction covers authentication, roles, errors, idempotency, pagination and rate limits.
- [`admin-openapi.yaml`](admin-openapi.yaml): the Admin API for staff (`/internal/admin/v1`, OpenAPI 3.1), served on the backend's admin port and called only by the admin console (`apps/admin`). Its introduction covers the network, the staff identity with a second factor, staff roles (`x-staff-role`) and the audit.
- [`tracking-protocol.schema.json`](tracking-protocol.schema.json): Tracking API (`/t/v1`), request body of `POST /t/v1/events`. Limits that JSON Schema cannot express (body size, flattened property count, site-wide limits, timestamp window) are listed under `x-limits` and enforced by the server.
- [`reason-codes.yaml`](reason-codes.yaml) and [`problem-details.schema.json`](problem-details.schema.json): the reason-code catalogue and the RFC 9457 error format shared by all APIs. The rules are in [`reason-codes.md`](reason-codes.md).
- [`examples/`](examples): example requests and responses
  - `tracking/valid/`: requests the schema must accept
  - `tracking/invalid/`: requests it must reject, named `<reason_code>--<description>.json` after the code the server returns
  - `responses/`: example `202` and problem-details responses

## Checking the contracts

```sh
pnpm --filter @openmetrics/contracts lint   # Redocly, rules in redocly.yaml
pnpm --filter @openmetrics/contracts test   # schemas, examples, reason codes
```

`lint` runs [Redocly CLI](https://redocly.com/docs/cli) on `openapi.yaml` and `admin-openapi.yaml` with the ruleset in [`redocly.yaml`](redocly.yaml): the strict recommended rules, plus errors for missing operation IDs, summaries, tags, `4xx` responses and problem-details error bodies, examples that do not match their schema, and unused components. Redocly's anonymous usage telemetry is turned off in the script.

`scripts/validate.mjs` compiles the schemas in Ajv strict mode, checks every example and the reason-code catalogue, and fails if a reason code the schema can detect has no invalid example. For `openapi.yaml` it validates every example against its schema, checks that error examples match the catalogue, and checks that every operation documents authentication (`x-required-role`), its error responses, `X-Request-Id`, and `Idempotency-Key` on writes, and that metric names match [docs/metrics.md](../docs/metrics.md). For `admin-openapi.yaml` it validates the examples the same way and checks that every operation is under `/internal/admin/v1/`, names a staff role, needs a token, documents `401`, `403` and `500`, and that every write requires a reason. They also run as part of the root `pnpm lint` and `pnpm test`, and in the **Contracts (lint, validate)** CI job whenever `contracts/`, `docs/metrics.md`, the lockfile or the workflow changes. A broken contract or a failing example fails the pull request.

Clients, server interfaces and test fixtures are generated from these files. See [docs/ARCHITECTURE.md](../docs/ARCHITECTURE.md), section 10.3.
