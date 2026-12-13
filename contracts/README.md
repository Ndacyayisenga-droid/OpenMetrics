# contracts

The source of truth for every API:

- `openapi.yaml`: Management, Stats and Admin APIs
- [`tracking-protocol.schema.json`](tracking-protocol.schema.json): Tracking API (`/t/v1`), request body of `POST /t/v1/events`. Limits that JSON Schema cannot express (body size, flattened property count, site-wide limits, timestamp window) are listed under `x-limits` and enforced by the server.
- [`reason-codes.yaml`](reason-codes.yaml) and [`problem-details.schema.json`](problem-details.schema.json): the reason-code catalogue and the RFC 9457 error format shared by all APIs. The rules are in [`reason-codes.md`](reason-codes.md).
- [`examples/`](examples): example requests and responses
  - `tracking/valid/`: requests the schema must accept
  - `tracking/invalid/`: requests it must reject, named `<reason_code>--<description>.json` after the code the server returns
  - `responses/`: example `202` and problem-details responses

## Checking the contracts

```sh
pnpm --filter @openmetrics/contracts test
```

`scripts/validate.mjs` compiles the schemas in Ajv strict mode, checks every example and the reason-code catalogue, and fails if a reason code the schema can detect has no invalid example. It also runs as part of `pnpm test`.

Clients, server interfaces and test fixtures are generated from these files. See [docs/ARCHITECTURE.md](../docs/ARCHITECTURE.md), section 10.3.
