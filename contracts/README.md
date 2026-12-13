# contracts

The source of truth for every API:

- `openapi.yaml`: Management, Stats and Admin APIs
- `tracking-protocol.schema.json`: Tracking API (`/t/v1`)
- [`reason-codes.yaml`](reason-codes.yaml) and [`problem-details.schema.json`](problem-details.schema.json): the reason-code catalogue and the RFC 9457 error format shared by all APIs. The rules are in [`reason-codes.md`](reason-codes.md).
- [`examples/`](examples): example requests and responses that must validate against the schemas

Clients, server interfaces and test fixtures are generated from these files. See [docs/ARCHITECTURE.md](../docs/ARCHITECTURE.md), section 10.3.
