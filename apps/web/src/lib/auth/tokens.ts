/**
 * The tokens Auth.js keeps in the encrypted session cookie, and their refresh. Only the server reads
 * them: the session handed to pages carries the user's name and email, never a token.
 *
 * Zitadel rotates refresh tokens: a used refresh token is rejected afterwards. Tokens are therefore
 * refreshed in one place only, src/proxy.ts, which can store the new cookie, and parallel requests
 * with the same refresh token share one refresh (per server instance).
 */
import type { JWT } from "next-auth/jwt";

/** Signed-in sessions last a week without activity; every page view extends them. */
export const SESSION_MAX_AGE_SECONDS = 7 * 24 * 60 * 60;

/** Refresh this long before the access token expires, so a request never reaches the backend with an expired one. */
export const REFRESH_MARGIN_SECONDS = 60;

export interface SessionTokens {
  accessToken?: string;
  refreshToken?: string;
  /** Only sent back as `id_token_hint` at sign-out, so the provider ends this session without asking. */
  idToken?: string;
  /** Expiry of the access token, in seconds since the epoch. */
  expiresAt?: number;
  /** The identity provider's session ID (the ID token's `sid`), to mark this browser among the user's sessions. */
  sessionId?: string;
  /** When the provider last confirmed that the session is still active, in seconds since the epoch. */
  checkedAt?: number;
  /** Set when the tokens could not be refreshed; the user must sign in again. */
  error?: "RefreshFailed";
}

declare module "next-auth/jwt" {
  interface JWT {
    accessToken?: SessionTokens["accessToken"];
    refreshToken?: SessionTokens["refreshToken"];
    idToken?: SessionTokens["idToken"];
    expiresAt?: SessionTokens["expiresAt"];
    sessionId?: SessionTokens["sessionId"];
    checkedAt?: SessionTokens["checkedAt"];
    error?: SessionTokens["error"];
  }
}

/** How often the proxy asks the provider whether the session is still active, so an ended session signs out within a minute. */
export const SESSION_CHECK_SECONDS = 60;

/** Whether the session is due for a check with the provider. */
export function needsSessionCheck(token: SessionTokens, nowSeconds = Date.now() / 1000): boolean {
  return typeof token.checkedAt !== "number" || nowSeconds - token.checkedAt >= SESSION_CHECK_SECONDS;
}

/**
 * The `sid` claim of an ID token, or undefined. The token is not verified here: it came from the provider's token
 * endpoint over TLS, and the session ID only marks a list entry.
 */
export function idTokenSessionId(idToken: string | undefined): string | undefined {
  const payload = idToken?.split(".")[1];
  if (!payload) return undefined;
  try {
    const claims = JSON.parse(Buffer.from(payload, "base64url").toString("utf8")) as Record<string, unknown>;
    return typeof claims.sid === "string" && /^[A-Za-z0-9_-]{1,100}$/.test(claims.sid) ? claims.sid : undefined;
  } catch {
    return undefined;
  }
}

/**
 * Asks the provider's userinfo endpoint whether the access token's session is still active. Only a refusal
 * (401 or 403) counts as ended; when the provider cannot be reached the session is kept, so an outage signs nobody out.
 */
export async function sessionIsActive(accessToken: string, userinfoEndpoint: string, doFetch: typeof fetch = fetch): Promise<boolean> {
  try {
    const response = await doFetch(userinfoEndpoint, {
      headers: { Authorization: `Bearer ${accessToken}` },
      signal: AbortSignal.timeout(5_000),
      cache: "no-store",
    });
    if (response.status === 401 || response.status === 403) {
      console.warn(`Session check refused: HTTP ${response.status}`);
      return false;
    }
    return true;
  } catch (error) {
    console.warn(`Session check failed: ${error instanceof Error ? error.message : String(error)}`);
    return true;
  }
}

export function needsRefresh(token: SessionTokens, nowSeconds = Date.now() / 1000): boolean {
  return typeof token.expiresAt === "number" && token.expiresAt - REFRESH_MARGIN_SECONDS <= nowSeconds;
}

export interface OidcClient {
  tokenEndpoint: string;
  clientId: string;
  clientSecret: string;
  fetch?: typeof fetch;
}

const inFlight = new Map<string, Promise<JWT>>();

/** How long a finished refresh stays shared, for requests that still carry the old cookie. */
const SHARE_FOR_MS = 30_000;

/**
 * Exchanges the refresh token for new tokens. Returns the token with `error: "RefreshFailed"` when the
 * provider refuses (expired, revoked or already used refresh token) or cannot be reached.
 */
export function refreshTokens(token: JWT, client: OidcClient): Promise<JWT> {
  const refreshToken = token.refreshToken;
  if (!refreshToken) return Promise.resolve({ ...token, error: "RefreshFailed" });
  const pending = inFlight.get(refreshToken);
  if (pending) return pending;
  const result = requestRefresh(token, refreshToken, client);
  inFlight.set(refreshToken, result);
  setTimeout(() => inFlight.delete(refreshToken), SHARE_FOR_MS).unref?.();
  return result;
}

async function requestRefresh(token: JWT, refreshToken: string, client: OidcClient): Promise<JWT> {
  const doFetch = client.fetch ?? fetch;
  try {
    const response = await doFetch(client.tokenEndpoint, {
      method: "POST",
      headers: {
        Authorization: `Basic ${basicCredentials(client.clientId, client.clientSecret)}`,
        "Content-Type": "application/x-www-form-urlencoded",
      },
      body: new URLSearchParams({ grant_type: "refresh_token", refresh_token: refreshToken }),
      signal: AbortSignal.timeout(10_000),
      cache: "no-store",
    });
    const body = (await response.json().catch(() => ({}))) as Record<string, unknown>;
    if (!response.ok || typeof body.access_token !== "string") {
      console.warn(`Token refresh refused: HTTP ${response.status} ${typeof body.error === "string" ? body.error : ""}`.trim());
      return { ...token, error: "RefreshFailed" };
    }
    return {
      ...token,
      accessToken: body.access_token,
      // Zitadel returns a new refresh token every time; keep the old one only if a provider does not.
      refreshToken: typeof body.refresh_token === "string" ? body.refresh_token : refreshToken,
      idToken: typeof body.id_token === "string" ? body.id_token : token.idToken,
      sessionId: (typeof body.id_token === "string" ? idTokenSessionId(body.id_token) : undefined) ?? token.sessionId,
      expiresAt: Math.floor(Date.now() / 1000) + (typeof body.expires_in === "number" ? body.expires_in : 300),
      error: undefined,
    };
  } catch (error) {
    console.warn(`Token refresh failed: ${error instanceof Error ? error.message : String(error)}`);
    return { ...token, error: "RefreshFailed" };
  }
}

/** HTTP Basic credentials as RFC 6749 section 2.3.1 asks: form-encoded ID and secret, then Base64. */
export function basicCredentials(clientId: string, clientSecret: string): string {
  const encode = (value: string) => encodeURIComponent(value).replace(/%20/g, "+");
  return Buffer.from(`${encode(clientId)}:${encode(clientSecret)}`).toString("base64");
}

const checksInFlight = new Map<string, Promise<boolean>>();

/** Like `sessionIsActive`, but parallel requests with the same access token share one check (per server instance). */
export function checkSession(accessToken: string, userinfoEndpoint: string, doFetch: typeof fetch = fetch): Promise<boolean> {
  const pending = checksInFlight.get(accessToken);
  if (pending) return pending;
  const result = sessionIsActive(accessToken, userinfoEndpoint, doFetch);
  checksInFlight.set(accessToken, result);
  setTimeout(() => checksInFlight.delete(accessToken), SHARE_FOR_MS).unref?.();
  return result;
}

/** Forgets shared refreshes and session checks (tests). */
export function resetRefreshes(): void {
  inFlight.clear();
  checksInFlight.clear();
}
