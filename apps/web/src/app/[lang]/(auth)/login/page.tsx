import type { Metadata } from "next";
import { Suspense } from "react";
import { redirect } from "next/navigation";
import { cookies } from "next/headers";
import { connection } from "next/server";
import { KeepInvitationToken } from "@/components/invitations/KeepInvitationToken";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { auth } from "@/auth";
import { login } from "@/lib/auth/actions";
import { safeCallbackUrl } from "@/lib/auth/callback-url";
import { authMode, FIXTURES_SIGNED_OUT_COOKIE } from "@/lib/auth/mode";
import { initLocale } from "@/lib/i18n/request-locale";
import { INVITATION_PAGE } from "@/lib/invitation-token";
import { t, type MessageKey } from "@/lib/messages";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return {
    title: t("auth.signIn.pageTitle"),
  };
}

/** Errors that Auth.js or src/proxy.ts pass in `?error=`; anything else gets the general message. */
const errorMessages: Record<string, MessageKey> = {
  SessionExpired: "auth.error.SessionExpired",
};

/**
 * The sign-in page. Signing in happens on the identity provider's hosted page; this page explains that
 * and starts it with one button, so a link or the browser cannot start a sign-in on its own.
 */
export default async function LoginPage({ searchParams }: PageProps<"/[lang]/login">) {
  await initLocale();
  return (
    <Suspense fallback={<Card className="h-72 w-full max-w-sm" aria-hidden />}>
      <SignIn searchParams={searchParams} />
    </Suspense>
  );
}

/** Reads the request (query, session), so it renders per request inside the page's Suspense boundary. */
async function SignIn({ searchParams }: Pick<PageProps<"/[lang]/login">, "searchParams">) {
  // Request time only: reading the session decrypts the cookie (crypto), which Next.js refuses while prerendering.
  await connection();
  const params = await searchParams;
  const callbackUrl = safeCallbackUrl(params.callbackUrl);
  const fixtures = authMode() === "fixtures";

  // Already signed in: go on.
  const signedIn = fixtures ? !(await cookies()).has(FIXTURES_SIGNED_OUT_COOKIE) : Boolean((await auth())?.user && !params.error);
  if (signedIn) redirect(callbackUrl);

  const error = typeof params.error === "string" ? params.error : undefined;

  return (
    <Card className="w-full max-w-sm gap-5 px-6 py-8">
      {callbackUrl === INVITATION_PAGE && <KeepInvitationToken />}
      <div className="flex flex-col gap-2 text-center">
        <p className="text-sm font-medium text-violet-600">{t("app.name")}</p>
        <h1 className="text-xl font-medium">{t("auth.signIn.title")}</h1>
        <p className="text-sm text-muted-foreground">
          {t(callbackUrl === INVITATION_PAGE ? "auth.signIn.invitationText" : "auth.signIn.text")}
        </p>
      </div>
      {error && (
        <p role="alert" className="rounded-lg bg-destructive/10 px-3 py-2 text-sm text-destructive">
          {t(errorMessages[error] ?? "auth.error.default")}
        </p>
      )}
      <form action={login} className="flex flex-col gap-3">
        <input type="hidden" name="callbackUrl" value={callbackUrl} />
        {/* violet-600: white text on the primary colour (#8b5cf6) misses the 4.5:1 contrast for small text. */}
        <Button type="submit" className="h-10 bg-violet-600 hover:bg-violet-700">
          {t("auth.signIn.button")}
        </Button>
      </form>
      {fixtures && <p className="text-center text-xs text-muted-foreground">{t("auth.signIn.fixtures")}</p>}
    </Card>
  );
}
