/**
 * Auth.js: staff sign in with the staff identity provider's OIDC client, separate from the customers' (docs/admin.md).
 *
 * The session is a JWT encrypted with `AUTH_SECRET` in an HTTP-only cookie and lasts eight hours at most. It holds
 * the access token for the server; the session pages and the browser see holds only the name and email. There is no
 * refresh token: when the access token expires, staff sign in again. The Admin API checks the second factor and the
 * staff role of every call.
 */
import NextAuth from "next-auth";
import Zitadel from "next-auth/providers/zitadel";
import { staffOidcSettings } from "@/lib/config";
import { STAFF_SESSION_SECONDS, staffJwt, staffSession } from "@/lib/tokens";

export const { handlers, auth, signIn, signOut } = NextAuth(() => {
  const settings = staffOidcSettings();
  return {
    providers: [
      Zitadel({
        issuer: settings.issuer,
        clientId: settings.clientId,
        clientSecret: settings.clientSecret,
        authorization: { params: { scope: "openid profile email" } },
      }),
    ],
    session: { strategy: "jwt", maxAge: STAFF_SESSION_SECONDS },
    pages: { signIn: "/login", error: "/login" },
    callbacks: { jwt: staffJwt, session: staffSession },
  };
});
