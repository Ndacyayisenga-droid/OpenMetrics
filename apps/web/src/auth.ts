/**
 * Auth.js: OpenID Connect sign-in with the identity provider (ADR 002, ADR 010, docs/identity.md).
 *
 * The session is a JWT encrypted with `AUTH_SECRET` in an HTTP-only cookie. It holds the access and
 * refresh tokens for the server; the session object that pages and the browser can see holds only the
 * user's name and email. Tokens are refreshed in src/proxy.ts, the one place that can store the new
 * cookie (see src/lib/auth/tokens.ts).
 */
import NextAuth from "next-auth";
import Zitadel from "next-auth/providers/zitadel";
import { jwtCallback, sessionCallback } from "@/lib/auth/callbacks";
import { oidcSettings, revokeRefreshToken } from "@/lib/auth/oidc";
import { SESSION_MAX_AGE_SECONDS, type SessionTokens } from "@/lib/auth/tokens";

declare module "next-auth" {
  interface Session {
    error?: SessionTokens["error"];
  }
}

export const { handlers, auth, signIn, signOut } = NextAuth(() => {
  const settings = oidcSettings();
  return {
    providers: [
      Zitadel({
        issuer: settings.issuer,
        clientId: settings.clientId,
        clientSecret: settings.clientSecret,
        // offline_access: a refresh token, so the session outlives the access token.
        authorization: { params: { scope: "openid profile email offline_access" } },
      }),
    ],
    session: { strategy: "jwt", maxAge: SESSION_MAX_AGE_SECONDS },
    pages: { signIn: "/login", error: "/login" },
    callbacks: { jwt: jwtCallback, session: sessionCallback },
    events: {
      async signOut(message) {
        if ("token" in message && message.token?.refreshToken) {
          await revokeRefreshToken(message.token.refreshToken, settings);
        }
      },
    },
  };
});
