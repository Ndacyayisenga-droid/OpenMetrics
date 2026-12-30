import "server-only";
import { cache } from "react";
import { cookies, headers } from "next/headers";
import { redirect } from "next/navigation";
import { connection } from "next/server";
import { operationExamples } from "@openmetrics/api-client";
import { auth } from "@/auth";
import { readSessionToken, requestProtocol } from "@/lib/auth/cookie";
import { authMode } from "@/lib/auth/mode";
import { providerPicture } from "@/lib/auth/picture";
import { toCurrentUser } from "@/lib/data/mappers";
import type { CurrentUser } from "@/lib/data/types";

/**
 * The signed-in user, from the session (name, email and profile picture of the identity provider's ID token). In
 * fixture mode, the contract's example user. Cached per request.
 */
export const getSessionUser = cache(async (): Promise<CurrentUser> => {
  // Per request, never at build time: the session and the sign-in configuration exist only then.
  await connection();
  if (authMode() === "fixtures") return toCurrentUser(operationExamples.getMe.examples.user);
  const session = await auth();
  if (!session?.user?.email || session.error) redirect("/login");
  const user = toCurrentUser({ display_name: session.user.name ?? null, email: session.user.email });
  const picture = providerPicture(session.user.image, process.env.AUTH_ZITADEL_ISSUER);
  return picture ? { ...user, picture } : user;
});

/**
 * The access token for calls to the backend, read from the encrypted session cookie. Server only:
 * it never goes into a page, a prop or the browser. `null` in fixture mode or without a session.
 */
export async function getAccessToken(): Promise<string | null> {
  await connection();
  if (authMode() === "fixtures") return null;
  const headerList = await headers();
  const session = await readSessionToken((await cookies()).toString(), requestProtocol(headerList, "http"));
  return session && !session.token.error ? (session.token.accessToken ?? null) : null;
}

/**
 * The identity provider's ID of this browser's session, to mark it among the user's sessions. Server only; undefined
 * in fixture mode, without a session, or when the provider sent no session ID.
 */
export async function getSessionId(): Promise<string | undefined> {
  await connection();
  if (authMode() === "fixtures") return undefined;
  const headerList = await headers();
  const session = await readSessionToken((await cookies()).toString(), requestProtocol(headerList, "http"));
  return session && !session.token.error ? session.token.sessionId : undefined;
}
