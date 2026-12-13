# 002. Next.js as backend for frontend; the browser never holds API tokens

- **Status:** Accepted
- **Date:** 2026-12-13
- **Related:** [ARCHITECTURE.md](../ARCHITECTURE.md) sections 5.5, 5.7 and 10.2; issue #27

## Context

The dashboard prototype (`apps/web`) is a Next.js application and is kept (principle 8 in section 1.1). It will call the backend's Management and Stats APIs on behalf of signed-in users.

If the browser held the OIDC access token (a single-page application calling the API directly), any cross-site scripting flaw, browser extension or leaked log could take the token and act as the user. Tokens in `localStorage` or readable cookies are the most common way such attacks succeed. Analytics data is customer data, so the dashboard needs a stronger default.

Options considered:

1. Browser calls the backend directly with a token held in JavaScript.
2. Next.js acts as a **backend for frontend (BFF)**: it holds the session on the server side and calls the backend from Server Components, route handlers and server actions.

## Decision

`apps/web` is a **BFF**:

- **Auth.js** handles the OIDC sign-in and keeps the session in an **encrypted, HTTP-only cookie**. Access and refresh tokens never reach browser JavaScript; they are refreshed on the server.
- **Server Components fetch data** with the user's access token; Client Components receive data as props and handle interaction. Mutations go through route handlers or server actions with CSRF protection.
- Site, environment, date range and filters live in the **URL** (`nuqs`), so server rendering has everything it needs.
- `src/lib/data/*` is the only data access layer, typed by the generated client (`packages/api-client`); one API client wrapper maps problem-details responses to user-facing messages.
- Settings that `next.config.ts` reads, such as `BACKEND_URL`, are build arguments, because Next.js evaluates that file at build time.

## Consequences

- A script injected into the page cannot read the user's token; the blast radius of a front-end flaw is limited to what the session can do through the BFF.
- The backend sees ordinary bearer tokens and stays a plain OIDC resource server; it does not care whether the caller is the BFF, the CLI or an SDK.
- Every dashboard request makes an extra hop (browser → Next.js → backend); Server Components and caching keep that cheap.
- The web app becomes a stateful component in the security model: its session secret must be managed and rotated, and it must run server-side (no static export).
- Until the backend implements the API, the same data functions run against Mock Service Worker fixtures generated from the contract (`API_MOCKING=enabled`).
