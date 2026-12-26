# packages

Shared JavaScript/TypeScript packages, part of the pnpm workspace (`packages/*`):

- [`api-client`](api-client): TypeScript types and client generated from `contracts/openapi.yaml` (Phase 0)
- [`tracker`](tracker): browser tracking script (Phase 1), published to npm as `@openmetrics/tracker` (Phase 3)
- [`sdk-react`](sdk-react): `@openmetrics/react`, a provider and hooks (Phase 3)
- [`sdk-next`](sdk-next): `@openmetrics/next`, one component for the App and Pages Routers (Phase 3)
- [`sdk-vue`](sdk-vue): `@openmetrics/vue`, a Vue 3 plugin (Phase 3)
- [`sdk-node`](sdk-node): `@openmetrics/node`, the Node.js server SDK with retries, a bounded buffer and flush on shutdown (Phase 3)
- [`cli`](cli): `@openmetrics/cli`, the `openmetrics` command: `validate` events against the event schemas, `send` events, `pull-types` (Phase 3)

The npm packages are versioned and published by release-please (`release-please-config.json`, `.github/workflows/release.yml`).

See [docs/ARCHITECTURE.md](../docs/ARCHITECTURE.md), section 19.2.
