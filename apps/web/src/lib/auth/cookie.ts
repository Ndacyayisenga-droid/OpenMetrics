/** Reading the Auth.js session cookie on the server, the same way in src/proxy.ts and in pages. */
import { getToken, type JWT } from "next-auth/jwt";

export const SESSION_COOKIE = "authjs.session-token";
export const SECURE_SESSION_COOKIE = `__Secure-${SESSION_COOKIE}`;

/**
 * Auth.js names the cookie after the protocol it sees: from AUTH_URL if set, else from the request.
 * Both names are tried, the expected one first.
 */
export function sessionCookieNames(requestProtocol: string | undefined, authUrl = process.env.AUTH_URL): string[] {
  const https = authUrl ? authUrl.startsWith("https:") : requestProtocol === "https";
  return https ? [SECURE_SESSION_COOKIE, SESSION_COOKIE] : [SESSION_COOKIE, SECURE_SESSION_COOKIE];
}

/** Decrypts the session from a `Cookie` header, or returns null when there is none or it is invalid. */
export async function readSessionToken(
  cookieHeader: string,
  requestProtocol: string | undefined,
  secret = process.env.AUTH_SECRET,
): Promise<{ token: JWT; cookieName: string } | null> {
  if (!secret) throw new Error("AUTH_SECRET is not set (docs/identity.md).");
  // Only the cookie: getToken would also accept an `Authorization: Bearer` header.
  const req = { headers: { cookie: cookieHeader } };
  for (const cookieName of sessionCookieNames(requestProtocol)) {
    const token = await getToken({ req, secret, cookieName, salt: cookieName, secureCookie: cookieName === SECURE_SESSION_COOKIE });
    if (token) return { token, cookieName };
  }
  return null;
}

/** The protocol of the request as the browser sent it, behind a TLS-terminating proxy too. */
export function requestProtocol(headers: Headers, fallback: string): string {
  return headers.get("x-forwarded-proto")?.split(",")[0]?.trim() || fallback.replace(":", "");
}

/** As Auth.js: browsers accept 4096 bytes per cookie, about 160 of which go to its name and attributes. */
const CHUNK_SIZE = 4096 - 160;

/**
 * The cookies that carry a session value: one cookie, or `name.0`, `name.1`, … as Auth.js writes them
 * when the value is too large for one (a long name or email in the ID token).
 */
export function sessionCookieParts(cookieName: string, value: string): { name: string; value: string }[] {
  if (value.length <= CHUNK_SIZE) return [{ name: cookieName, value }];
  const parts = [];
  for (let i = 0; i * CHUNK_SIZE < value.length; i++) {
    parts.push({ name: `${cookieName}.${i}`, value: value.slice(i * CHUNK_SIZE, (i + 1) * CHUNK_SIZE) });
  }
  return parts;
}

/** Whether a cookie belongs to the session `cookieName`: the cookie itself or one of its chunks. */
export function isSessionCookiePart(name: string, cookieName: string): boolean {
  if (name === cookieName) return true;
  const prefix = `${cookieName}.`;
  return name.startsWith(prefix) && /^\d+$/.test(name.slice(prefix.length));
}
