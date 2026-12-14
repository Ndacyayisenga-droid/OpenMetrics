# @openmetrics/api-client

TypeScript types and a typed fetch client for the Open Metrics Management and Stats APIs, generated from [`contracts/openapi.yaml`](../../contracts/openapi.yaml) with [openapi-typescript](https://openapi-ts.dev) and [openapi-fetch](https://openapi-ts.dev/openapi-fetch/).

## Use

```ts
import { createApiClient, unwrap, ApiError, type Schemas } from "@openmetrics/api-client";

const client = createApiClient({
  baseUrl: process.env.BACKEND_URL!,
  getAccessToken: () => session.accessToken,
});

const site: Schemas["Site"] = await unwrap(
  client.GET("/api/v1/sites/{site_id}", { params: { path: { site_id } } }),
);
```

- Paths, parameters, request bodies and responses are checked against the contract at compile time.
- `unwrap` returns the data or throws an `ApiError` with `status`, `code` (the reason code from `contracts/reason-codes.yaml`), `problem` (the RFC 9457 body) and `requestId`.
- List parameters are sent as one comma-separated value (`metrics=visitors,pageviews`), as the contract defines.
- Use the client **on the server only**: in route handlers, server actions and Server Components. The browser never holds API tokens (docs/ARCHITECTURE.md, section 5.7).
- In `apps/web`, use the wrapper in `src/lib/api/backend.ts` (`createBackendClient`, `callBackend`) instead: it adds the signed-in user's token, logs failed calls and turns failures into errors the error page can explain.

The package exports TypeScript source; `apps/web` lists it in `transpilePackages`.

## Generated code

- `src/generated/schema.ts`: the types (`paths`, `components`, `operations`).
- `src/generated/examples.ts`: `operationExamples`, every operation's method, path, success status and the contract's example responses, each checked against the types with `satisfies`; and `OperationSuccessBody`, the success body type per operation. Mock servers (the MSW handlers in `apps/web/src/mocks`) and tests are built from them.

Both are generated and committed, so API changes show up in pull request diffs. Do not edit them by hand.

| Command | What it does |
| --- | --- |
| `pnpm generate` (repository root) | Regenerates the file from the contract |
| `pnpm build` | Runs `generate --check` before the web build. Locally it updates stale files; on CI (`CI=true`) it fails instead, so a pull request that changes the contract without regenerating fails |

Turborepo reruns the check when `contracts/openapi.yaml` or `contracts/problem-details.schema.json` changes (see `turbo.json` in this folder).
