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
  /** Set when the tokens could not be refreshed; the user must sign in again. */
  error?: "RefreshFailed";
}

declare module "next-auth/jwt" {
  interface JWT {
    accessToken?: SessionTokens["accessToken"];
    refreshToken?: SessionTokens["refreshToken"];
    idToken?: SessionTokens["idToken"];
    expiresAt?: SessionTokens["expiresAt"];
    error?: SessionTokens["error"];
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

/** Forgets shared refreshes (tests). */
export function resetRefreshes(): void {
  inFlight.clear();
}
