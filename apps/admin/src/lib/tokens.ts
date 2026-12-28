/** What the staff session cookie holds, and what pages see of it (src/auth.ts). */
import type { Account, Session } from "next-auth";
import type { JWT } from "next-auth/jwt";

/** A staff session lasts a working day at most. */
export const STAFF_SESSION_SECONDS = 8 * 60 * 60;

declare module "next-auth/jwt" {
  interface JWT {
    accessToken?: string;
    /** Expiry of the access token, in seconds since the epoch. */
    expiresAt?: number;
  }
}

/** Keeps the identity and the access token on sign-in, nothing else; afterwards the token stays as it is. */
export function staffJwt({ token, account }: { token: JWT; account?: Account | null }): JWT {
  if (!account) return token;
  return {
    sub: token.sub,
    name: token.name,
    email: token.email,
    accessToken: account.access_token,
    expiresAt: account.expires_at,
  };
}

/** The session pages see: name, email and expiry, never a token. */
export function staffSession({ session, token }: { session: Session; token: JWT }): Session {
  return { expires: session.expires, user: { name: token.name ?? null, email: token.email ?? "" } } as Session;
}

/** The access token while it is valid for at least another 30 seconds, else undefined. */
export function usableAccessToken(token: JWT | null, nowSeconds = Date.now() / 1000): string | undefined {
  if (!token?.accessToken) return undefined;
  if (typeof token.expiresAt === "number" && token.expiresAt - 30 <= nowSeconds) return undefined;
  return token.accessToken;
}
