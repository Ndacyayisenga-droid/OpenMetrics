"use server";

import { cookies, headers } from "next/headers";
import { redirect } from "next/navigation";
import { signIn, signOut } from "@/auth";
import { safeCallbackUrl } from "@/lib/auth/callback-url";
import { readSessionToken, requestProtocol } from "@/lib/auth/cookie";
import { authMode, FIXTURES_SIGNED_OUT_COOKIE } from "@/lib/auth/mode";
import { endSessionUrl } from "@/lib/auth/oidc";

// Server actions: Next.js accepts them only from pages of this origin (Origin checked against Host),
// which protects sign-in and sign-out against cross-site requests.

/** Starts the sign-in at the identity provider, then returns to `callbackUrl`. */
export async function login(formData: FormData): Promise<void> {
  const callbackUrl = safeCallbackUrl(formData.get("callbackUrl"));
  if (authMode() === "fixtures") {
    (await cookies()).delete(FIXTURES_SIGNED_OUT_COOKIE);
    redirect(callbackUrl);
  }
  await signIn("zitadel", { redirectTo: callbackUrl });
}

/**
 * Ends the session here (the cookie is deleted and the refresh token revoked) and at the identity
 * provider, which then sends the browser back to the dashboard and so to the sign-in page.
 */
export async function logout(): Promise<void> {
  if (authMode() === "fixtures") {
    (await cookies()).set(FIXTURES_SIGNED_OUT_COOKIE, "1", { httpOnly: true, sameSite: "lax", path: "/" });
    redirect("/login");
  }
  const headerList = await headers();
  const session = await readSessionToken((await cookies()).toString(), requestProtocol(headerList, "http"));
  let target = "/login";
  try {
    target = await endSessionUrl(`${await appOrigin()}/`, session?.token.idToken);
  } catch (error) {
    console.warn(`Ending the identity provider session failed: ${error instanceof Error ? error.message : String(error)}`);
  }
  await signOut({ redirect: false });
  redirect(target);
}

/** The dashboard's public origin: AUTH_URL if set, else the request's host. */
async function appOrigin(): Promise<string> {
  if (process.env.AUTH_URL) return new URL(process.env.AUTH_URL).origin;
  const headerList = await headers();
  const host = headerList.get("x-forwarded-host") ?? headerList.get("host");
  const proto = headerList.get("x-forwarded-proto")?.split(",")[0]?.trim() ?? "http";
  return `${proto}://${host}`;
}
