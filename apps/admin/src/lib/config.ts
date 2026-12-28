/** The console's settings, from the environment (docs/admin.md). Server only. */
import "server-only";

/**
 * Fixture mode: no sign-in and no backend; the pages show the fixtures (src/lib/fixtures.ts), for `pnpm dev` and
 * trying the console. Refused when a staff identity provider is configured, so a deployment cannot fall into it.
 */
export function fixturesEnabled(env: Partial<Record<string, string | undefined>> = process.env): boolean {
  if (env.ADMIN_FIXTURES !== "enabled") return false;
  if (env.ADMIN_ZITADEL_ISSUER) {
    throw new Error("ADMIN_FIXTURES=enabled together with ADMIN_ZITADEL_ISSUER: fixture mode has no sign-in.");
  }
  return true;
}

/** The Admin API's base URL on the private network, without a trailing slash. */
export function adminApiUrl(env: Partial<Record<string, string | undefined>> = process.env): string {
  return (env.ADMIN_API_URL ?? "http://localhost:8090").replace(/\/$/, "");
}

/** The staff identity provider's OIDC client. */
export function staffOidcSettings(env: Partial<Record<string, string | undefined>> = process.env) {
  return {
    issuer: (env.ADMIN_ZITADEL_ISSUER ?? "").replace(/\/$/, ""),
    clientId: env.ADMIN_ZITADEL_ID ?? "",
    clientSecret: env.ADMIN_ZITADEL_SECRET ?? "",
  };
}
