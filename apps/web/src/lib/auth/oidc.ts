/** The identity provider's client settings and endpoints (OpenID Connect discovery), read on the server. */
import { basicCredentials, type OidcClient } from "@/lib/auth/tokens";

export interface OidcSettings {
  issuer: string;
  clientId: string;
  clientSecret: string;
}

export function oidcSettings(env: Partial<Record<string, string | undefined>> = process.env): OidcSettings {
  return {
    issuer: (env.AUTH_ZITADEL_ISSUER ?? "").replace(/\/$/, ""),
    clientId: env.AUTH_ZITADEL_ID ?? "",
    clientSecret: env.AUTH_ZITADEL_SECRET ?? "",
  };
}

interface Endpoints {
  token_endpoint: string;
  userinfo_endpoint?: string;
  end_session_endpoint?: string;
  revocation_endpoint?: string;
}

let discovery: Promise<Endpoints> | undefined;

/** The provider's endpoints from its discovery document, fetched once per server and retried after a failure. */
export function oidcEndpoints(settings: OidcSettings = oidcSettings()): Promise<Endpoints> {
  discovery ??= fetch(`${settings.issuer}/.well-known/openid-configuration`, { signal: AbortSignal.timeout(10_000) })
    .then(async (response) => {
      if (!response.ok) throw new Error(`OpenID discovery failed: HTTP ${response.status}`);
      return (await response.json()) as Endpoints;
    })
    .catch((error: unknown) => {
      discovery = undefined;
      throw error;
    });
  return discovery;
}

export async function oidcClient(settings: OidcSettings = oidcSettings()): Promise<OidcClient> {
  const { token_endpoint } = await oidcEndpoints(settings);
  return { tokenEndpoint: token_endpoint, clientId: settings.clientId, clientSecret: settings.clientSecret };
}

/** The provider's userinfo endpoint, where the proxy checks that a session is still active. */
export async function userinfoEndpoint(settings: OidcSettings = oidcSettings()): Promise<string | undefined> {
  return (await oidcEndpoints(settings)).userinfo_endpoint;
}

/** Revokes a refresh token at sign-out, so it cannot be used even if it was copied. Failures are only logged. */
export async function revokeRefreshToken(refreshToken: string, settings: OidcSettings = oidcSettings()): Promise<void> {
  try {
    const { revocation_endpoint } = await oidcEndpoints(settings);
    if (!revocation_endpoint) return;
    const response = await fetch(revocation_endpoint, {
      method: "POST",
      headers: {
        Authorization: `Basic ${basicCredentials(settings.clientId, settings.clientSecret)}`,
        "Content-Type": "application/x-www-form-urlencoded",
      },
      body: new URLSearchParams({ token: refreshToken, token_type_hint: "refresh_token" }),
      signal: AbortSignal.timeout(10_000),
    });
    if (!response.ok) console.warn(`Refresh token revocation refused: HTTP ${response.status}`);
  } catch (error) {
    console.warn(`Refresh token revocation failed: ${error instanceof Error ? error.message : String(error)}`);
  }
}

/**
 * Where the browser goes to end the provider's session (RP-initiated logout). The provider sends it
 * back to `postLogoutRedirectUri`, which must be registered for the client (deploy/zitadel/setup.mjs).
 * With the ID token as `id_token_hint` the provider ends exactly this session; without it, Zitadel asks
 * the user which account to sign out.
 */
export async function endSessionUrl(
  postLogoutRedirectUri: string,
  idToken?: string,
  settings: OidcSettings = oidcSettings(),
): Promise<string> {
  const { end_session_endpoint } = await oidcEndpoints(settings);
  if (!end_session_endpoint) return postLogoutRedirectUri;
  const url = new URL(end_session_endpoint);
  if (idToken) url.searchParams.set("id_token_hint", idToken);
  url.searchParams.set("client_id", settings.clientId);
  url.searchParams.set("post_logout_redirect_uri", postLogoutRedirectUri);
  return url.toString();
}
