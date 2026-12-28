/** The signed-in staff member's access token, read from the session cookie on the server. */
import "server-only";
import { getToken } from "next-auth/jwt";
import { cookies, headers } from "next/headers";
import { redirect } from "next/navigation";
import { fixturesEnabled } from "@/lib/config";
import { usableAccessToken } from "@/lib/tokens";

const COOKIE = "authjs.session-token";

/**
 * The access token for the Admin API. Redirects to sign-in without a session or once the token expired. In fixture
 * mode a placeholder, which the fixtures ignore. Server only: never in a page, a prop or the browser.
 */
export async function requireAccessToken(): Promise<string> {
  if (fixturesEnabled()) return "fixtures";
  const secret = process.env.AUTH_SECRET;
  if (!secret) throw new Error("AUTH_SECRET is not set (docs/admin.md).");
  const headerList = await headers();
  const https = (process.env.AUTH_URL ?? "").startsWith("https:")
    || headerList.get("x-forwarded-proto")?.split(",")[0]?.trim() === "https";
  const cookieName = https ? `__Secure-${COOKIE}` : COOKIE;
  // Only the cookie: getToken would also accept an `Authorization: Bearer` header.
  const token = await getToken({
    req: { headers: { cookie: (await cookies()).toString() } },
    secret,
    cookieName,
    salt: cookieName,
    secureCookie: https,
  });
  const accessToken = usableAccessToken(token);
  if (!accessToken) redirect("/login");
  return accessToken;
}
