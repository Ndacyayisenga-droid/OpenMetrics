/**
 * How users sign in (docs/identity.md, "Web app").
 *
 * - `oidc`: with the identity provider (Auth.js, Zitadel). Used when `AUTH_ZITADEL_ISSUER`,
 *   `AUTH_ZITADEL_ID` and `AUTH_ZITADEL_SECRET` are set, as `pnpm identity:setup` does in
 *   `apps/web/.env.local`.
 * - `fixtures`: everyone is the contract's example user. Only together with the contract fixtures
 *   (`API_MOCKING=enabled`), so no real data can ever be reached without a real sign-in: the quick
 *   path (`pnpm dev` without the identity provider) and the tests. `AUTH_MOCKING=enabled` forces it,
 *   for example in the Playwright smoke tests on a machine that has `.env.local`.
 *
 * Anything else is a configuration error and fails loudly instead of serving the dashboard unprotected.
 */
export type AuthMode = "oidc" | "fixtures";

type Env = Partial<Record<string, string | undefined>>;

export function authMode(env: Env = process.env): AuthMode {
  const apiMocking = env.API_MOCKING === "enabled";
  if (env.AUTH_MOCKING === "enabled") {
    if (!apiMocking) {
      throw new Error("AUTH_MOCKING=enabled requires API_MOCKING=enabled: fixture sign-in never reaches a real backend.");
    }
    return "fixtures";
  }
  if (env.AUTH_ZITADEL_ISSUER && env.AUTH_ZITADEL_ID && env.AUTH_ZITADEL_SECRET) return "oidc";
  if (apiMocking) return "fixtures";
  throw new Error(
    "Sign-in is not configured: set AUTH_ZITADEL_ISSUER, AUTH_ZITADEL_ID, AUTH_ZITADEL_SECRET and AUTH_SECRET " +
      "(`pnpm identity:setup` writes them for the local stack; see docs/identity.md).",
  );
}

/** In fixture mode, this cookie marks a signed-out browser, so sign-in and sign-out can be tried and tested. */
export const FIXTURES_SIGNED_OUT_COOKIE = "om_fixtures_signed_out";
