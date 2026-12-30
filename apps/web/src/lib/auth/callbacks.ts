/** The Auth.js callbacks that decide what the session cookie and the visible session contain (src/auth.ts). */
import type { Account, Session } from "next-auth";
import type { JWT } from "next-auth/jwt";
import { idTokenSessionId } from "@/lib/auth/tokens";

/**
 * Keeps the identity and the tokens on sign-in, nothing else; afterwards the token stays as it is
 * (refresh: src/proxy.ts). The ID token is kept only for the `id_token_hint` at sign-out, and its session ID to
 * mark this browser among the user's sessions.
 */
export function jwtCallback({ token, account }: { token: JWT; account?: Account | null }): JWT {
  if (!account) return token;
  return {
    sub: token.sub,
    name: token.name,
    email: token.email,
    // The profile picture's address, for the avatar; only shown when the identity provider serves it (see picture.ts).
    ...(token.picture ? { picture: token.picture } : {}),
    accessToken: account.access_token,
    refreshToken: account.refresh_token,
    idToken: account.id_token,
    expiresAt: account.expires_at,
    sessionId: idTokenSessionId(account.id_token),
    // Just signed in: the session is active, the proxy checks it again a minute from now.
    checkedAt: Math.floor(Date.now() / 1000),
  };
}

/**
 * The session pages and `/api/auth/session` see. Built from scratch, so no token can reach a page or
 * the browser by accident: name, email, the profile picture's address, expiry and a refresh error, nothing more.
 */
export function sessionCallback({ session, token }: { session: Session; token: JWT }): Session {
  return {
    expires: session.expires,
    user: { name: token.name ?? null, email: token.email ?? "", ...(token.picture ? { image: token.picture } : {}) },
    ...(token.error ? { error: token.error } : {}),
  } as Session;
}
