// CSRF protection for every request that can change something: server actions and route handlers.
//
// src/proxy.ts refuses a cross-site POST, PUT, PATCH or DELETE before any page, action or route handler
// runs. Next.js compares Origin and Host for server actions itself, but not for route handlers; this
// check covers both, without each handler having to remember it, and does not rely on the SameSite=Lax
// session cookie alone. Auth.js (/api/auth/*) protects its own endpoints with a CSRF token.

const SAFE_METHODS = new Set(["GET", "HEAD", "OPTIONS"]);

/**
 * Whether a request may change state. Safe methods always may. Otherwise the browser must say the request
 * comes from this site: `Sec-Fetch-Site: same-origin`, or, from browsers without fetch metadata, an
 * `Origin` whose host is the request's host (`X-Forwarded-Host` behind a reverse proxy, as Next.js
 * uses). A request with neither header is refused: browsers send `Origin` with every POST.
 */
export function isSameOriginRequest(method: string, headers: Headers): boolean {
  if (SAFE_METHODS.has(method.toUpperCase())) return true;

  const fetchSite = headers.get("sec-fetch-site");
  if (fetchSite) return fetchSite === "same-origin";

  const origin = headers.get("origin");
  const host = headers.get("x-forwarded-host")?.split(",")[0]?.trim() || headers.get("host");
  if (!origin || origin === "null" || !host) return false;
  try {
    return new URL(origin).host === host;
  } catch {
    return false;
  }
}
