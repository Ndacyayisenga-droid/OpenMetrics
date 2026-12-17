/**
 * Runs before every page request (Next.js proxy, formerly middleware).
 *
 * - Pages need a signed-in user; anyone else is sent to `/login`, which sends them back afterwards.
 * - The access token is refreshed here, shortly before it expires. This is the only place that can both
 *   store the new session cookie and pass the new token to the page rendered in the same request
 *   (src/lib/auth/tokens.ts explains why it must be one place).
 *
 * - Requests that can change something must come from this site (src/lib/csrf.ts).
 *
 * Auth.js endpoints (`/api/auth/*`, protected by Auth.js's own CSRF token), static files, the tracking script
 * (`/om.js`, loaded by the tracked websites) and the sign-in page are not matched; the sign-in form is a
 * server action, which Next.js checks itself.
 */
import { type NextRequest, NextResponse } from "next/server";
import { encode } from "next-auth/jwt";
import { isSessionCookiePart, readSessionToken, requestProtocol, SECURE_SESSION_COOKIE, sessionCookieParts } from "@/lib/auth/cookie";
import { authMode, FIXTURES_SIGNED_OUT_COOKIE } from "@/lib/auth/mode";
import { oidcClient } from "@/lib/auth/oidc";
import { needsRefresh, refreshTokens, SESSION_MAX_AGE_SECONDS } from "@/lib/auth/tokens";
import { isSameOriginRequest } from "@/lib/csrf";

export async function proxy(request: NextRequest) {
  if (!isSameOriginRequest(request.method, request.headers)) {
    return new NextResponse("Cross-site request refused.", { status: 403, headers: { "Content-Type": "text/plain; charset=utf-8" } });
  }

  if (authMode() === "fixtures") {
    return request.cookies.has(FIXTURES_SIGNED_OUT_COOKIE) ? toLogin(request) : NextResponse.next();
  }

  const secret = process.env.AUTH_SECRET;
  const session = await readSessionToken(request.headers.get("cookie") ?? "", requestProtocol(request.headers, request.nextUrl.protocol), secret);
  if (!session || session.token.error || !session.token.accessToken) {
    return toLogin(request, session?.token.error ? "SessionExpired" : undefined, session?.cookieName);
  }
  if (!needsRefresh(session.token)) return NextResponse.next();

  const refreshed = await refreshTokens(session.token, await oidcClient());
  if (refreshed.error) return toLogin(request, "SessionExpired", session.cookieName);

  const value = await encode({ token: refreshed, secret: secret!, salt: session.cookieName, maxAge: SESSION_MAX_AGE_SECONDS });
  const parts = sessionCookieParts(session.cookieName, value);
  const stale = request.cookies
    .getAll()
    .map(({ name }) => name)
    .filter((name) => isSessionCookiePart(name, session.cookieName) && !parts.some((part) => part.name === name));
  // The page rendered for this request reads the new cookie, the browser stores it for the next ones.
  for (const name of stale) request.cookies.delete(name);
  for (const part of parts) request.cookies.set(part.name, part.value);
  const response = NextResponse.next({ request: { headers: request.headers } });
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
  matcher: ["/((?!api/auth/|login(?:$|/)|_next/static|_next/image|favicon\\.ico|om\\.js$|.*\\.(?:png|svg|jpg|jpeg|gif|webp|ico|txt|xml)$).*)"],
};
