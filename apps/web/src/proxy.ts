/**
 * Runs before every page request (Next.js proxy, formerly middleware).
 *
 * - Pages need a signed-in user; anyone else is sent to `/login`, which sends them back afterwards. The sign-in
 *   page, report-email links and shared dashboards are public; the documentation is the documentation site, and
 *   the former `/docs` pages redirect there before this runs (next.config.ts).
 * - Once a minute the identity provider is asked whether the session is still active, so a session the user ended
 *   elsewhere (Settings → General) signs this browser out within a minute.
 * - The access token is refreshed here, shortly before it expires. This is the only place that can both
 *   store the new session cookie and pass the new token to the page rendered in the same request
 *   (src/lib/auth/tokens.ts explains why it must be one place).
 *
 * - Requests that can change something must come from this site (src/lib/csrf.ts).
 * - Every page gets the Content Security Policy (src/lib/security-headers.ts).
 * - Every page is rendered in the request's language (src/lib/i18n/proxy-locale.ts): the path gets the language in
 *   front (`/settings` is rendered as `/de/settings`) without changing the address in the browser. A signed-in user's
 *   language is copied into the language cookie at their first request in a browser without one.
 *
 * The sign-in page is matched for its policy only; it needs no session, and its form is a server action, which
 * Next.js checks itself. Auth.js endpoints (`/api/auth/*`, protected by Auth.js's own CSRF token), static files and
 * the tracking script (`/om.js` and the releases at `/s/om.<hash>.js` with their debug builds at `/s/om.debug.<hash>.js`, loaded by the tracked websites) are not matched.
 */
import { type NextRequest, NextResponse } from "next/server";
import { encode } from "next-auth/jwt";
import { isSessionCookiePart, readSessionToken, requestProtocol, SECURE_SESSION_COOKIE, sessionCookieParts } from "@/lib/auth/cookie";
import { authMode, FIXTURES_SIGNED_OUT_COOKIE } from "@/lib/auth/mode";
import { oidcClient, userinfoEndpoint } from "@/lib/auth/oidc";
import { checkSession, needsRefresh, needsSessionCheck, refreshTokens, SESSION_MAX_AGE_SECONDS } from "@/lib/auth/tokens";
import { isSameOriginRequest } from "@/lib/csrf";
import { backendUrl } from "@/lib/api/backend";
import { LOCALE_COOKIE_MAX_AGE } from "@/lib/i18n/cookie";
import { toLocale } from "@/lib/i18n/locales";
import { LOCALE_COOKIE, localizedPath, requestLocale } from "@/lib/i18n/proxy-locale";
import { reportRequestError } from "@/lib/error-tracking";
import { contentSecurityPolicy } from "@/lib/security-headers";

export async function proxy(request: NextRequest) {
  try {
    return await handle(request);
  } catch (error) {
    // Next.js does not pass errors of a Node.js proxy to instrumentation's onRequestError, so they are reported here.
    await reportRequestError(error, { method: request.method }, { routePath: "/proxy", routeType: "proxy" });
    throw error;
  }
}

async function handle(request: NextRequest) {
  if (!isSameOriginRequest(request.method, request.headers)) {
    return new NextResponse("Cross-site request refused.", { status: 403, headers: { "Content-Type": "text/plain; charset=utf-8" } });
  }
  const policy = contentSecurityPolicy({
    development: process.env.NODE_ENV === "development",
    issuer: process.env.AUTH_ZITADEL_ISSUER,
    objectStorage: process.env.OBJECT_STORAGE_URL,
  });
  const response = await guard(request);
  response.headers.set("Content-Security-Policy", policy);
  return response;
}

/**
 * Sends a request without a usable session to the sign-in page, checks once a minute that the session is still active
 * at the identity provider, and refreshes the access token when it is due.
 */
async function guard(request: NextRequest): Promise<NextResponse> {
  if (isPublicPage(request.nextUrl.pathname)) return pass(request);

  if (authMode() === "fixtures") {
    return request.cookies.has(FIXTURES_SIGNED_OUT_COOKIE) ? toLogin(request) : pass(request);
  }

  const secret = process.env.AUTH_SECRET;
  const session = await readSessionToken(request.headers.get("cookie") ?? "", requestProtocol(request.headers, request.nextUrl.protocol), secret);
  if (!session || session.token.error || !session.token.accessToken) {
    return toLogin(request, session?.token.error ? "SessionExpired" : undefined, session?.cookieName);
  }
  const now = Date.now() / 1000;
  let token = session.token;
  let changed = false;
  // Is the session still active at the provider (it may have been ended from another browser)? Asked with the
  // current access token, before any refresh, because a token issued after the session ended would pass. An expired
  // token cannot be asked with; it is refreshed and asked with next time.
  if ((needsSessionCheck(token, now) || needsRefresh(token, now)) && typeof token.expiresAt === "number" && token.expiresAt > now) {
    const endpoint = await userinfoEndpoint().catch(() => undefined);
    if (endpoint) {
      if (!(await checkSession(token.accessToken!, endpoint))) return toLogin(request, "SessionExpired", session.cookieName);
      token = { ...token, checkedAt: Math.floor(now) };
      changed = true;
    }
  }
  if (needsRefresh(token, now)) {
    const refreshed = await refreshTokens(token, await oidcClient());
    if (refreshed.error) return toLogin(request, "SessionExpired", session.cookieName);
    token = refreshed;
    changed = true;
  }
  const locale = await syncLocale(request, token.accessToken!);
  if (!changed) return withLocaleCookie(pass(request), locale);

  const value = await encode({ token, secret: secret!, salt: session.cookieName, maxAge: SESSION_MAX_AGE_SECONDS });
  const parts = sessionCookieParts(session.cookieName, value);
  const stale = request.cookies
    .getAll()
    .map(({ name }) => name)
    .filter((name) => isSessionCookiePart(name, session.cookieName) && !parts.some((part) => part.name === name));
  // The page rendered for this request reads the new cookie, the browser stores it for the next ones.
  for (const name of stale) request.cookies.delete(name);
  for (const part of parts) request.cookies.set(part.name, part.value);
  const response = withLocaleCookie(pass(request), locale);
  for (const name of stale) response.cookies.delete(name);
  for (const part of parts) {
    response.cookies.set(part.name, part.value, {
      httpOnly: true,
      sameSite: "lax",
      path: "/",
      secure: session.cookieName === SECURE_SESSION_COOKIE,
      maxAge: SESSION_MAX_AGE_SECONDS,
    });
  }
  return response;
}

/** Renders the page in the request's language, with the request's headers (a refreshed session cookie, if any). */
function pass(request: NextRequest) {
  const locale = requestLocale(request.cookies.get(LOCALE_COOKIE)?.value, request.headers.get("accept-language"));
  const url = request.nextUrl.clone();
  url.pathname = localizedPath(locale, request.nextUrl.pathname);
  return NextResponse.rewrite(url, { request: { headers: request.headers } });
}

/**
 * Copies the signed-in user's language (`users.locale`) into the language cookie when this browser has none yet, so
 * the account's language applies in every browser. Returns the language it set, or undefined when it set none (a
 * cookie already there, or the account cannot be read right now: the browser's language applies until next time).
 */
async function syncLocale(request: NextRequest, accessToken: string): Promise<string | undefined> {
  if (request.cookies.has(LOCALE_COOKIE)) return undefined;
  try {
    const response = await fetch(`${backendUrl()}/api/v1/me`, {
      headers: { Authorization: `Bearer ${accessToken}`, Accept: "application/json" },
      signal: AbortSignal.timeout(2_000),
    });
    if (!response.ok) return undefined;
    const locale = toLocale(((await response.json()) as { locale?: string }).locale);
    if (!locale) return undefined;
    request.cookies.set(LOCALE_COOKIE, locale);
    return locale;
  } catch {
    return undefined;
  }
}

/** Stores the language `syncLocale` copied in the browser, so the next requests need not ask again. */
function withLocaleCookie(response: NextResponse, locale: string | undefined): NextResponse {
  if (locale) {
    response.cookies.set(LOCALE_COOKIE, locale, {
      httpOnly: true,
      sameSite: "lax",
      path: "/",
      secure: process.env.NODE_ENV === "production",
      maxAge: LOCALE_COOKIE_MAX_AGE,
    });
  }
  return response;
}

/** Pages anyone may open: the sign-in page, the links in report emails and shared dashboards. */
function isPublicPage(pathname: string) {
  return ["/login", "/emails", "/share"].some((page) => pathname === page || pathname.startsWith(`${page}/`));
}

function toLogin(request: NextRequest, error?: "SessionExpired", staleCookie?: string) {
  const login = new URL("/login", request.nextUrl);
  const target = `${request.nextUrl.pathname}${request.nextUrl.search}`;
  if (target !== "/") login.searchParams.set("callbackUrl", target);
  if (error) login.searchParams.set("error", error);
  const response = NextResponse.redirect(login);
  if (staleCookie) {
    for (const { name } of request.cookies.getAll()) {
      if (isSessionCookiePart(name, staleCookie)) response.cookies.delete(name);
    }
  }
  return response;
}

export const config = {
  matcher: ["/((?!api/auth/|_next/static|_next/image|favicon\\.ico|om\\.js$|s/om\\.(?:debug\\.)?[0-9a-f]+\\.js$|.*\\.(?:png|svg|jpg|jpeg|gif|webp|ico|txt|xml)$).*)"],
};
