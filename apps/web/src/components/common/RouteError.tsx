"use client";

import { useEffect } from "react";
import Link from "next/link";
import { RotateCw, TriangleAlert } from "lucide-react";
import { PageShell } from "@/components/common/PageHeader";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { apiErrorMessages, parseApiErrorDigest } from "@/lib/api/errors";
import { logout } from "@/lib/auth/actions";
import { reportBrowserError } from "@/lib/browser-errors";
import { t } from "@/lib/messages";
import { cn } from "@/lib/utils";

interface RouteErrorProps {
  error: unknown;
  retry: () => void;
}

/** The server-side log identifier Next.js attaches to errors from Server Components. */
function digestOf(error: unknown): string | undefined {
  if (error instanceof Error && "digest" in error && typeof error.digest === "string") {
    return error.digest;
  }
  return undefined;
}

/**
 * Friendly error state for a route, shown by `error.tsx`. It never shows the
 * error message itself (it may contain internal details). A failed backend call
 * (src/lib/api/backend.ts) gets the message for its reason code and shows the
 * request id; any other error shows the digest. Support matches either against
 * the server logs.
 */
export function RouteError({ error, retry }: RouteErrorProps) {
  const digest = digestOf(error);
  const apiError = parseApiErrorDigest(digest);
  const messages = apiErrorMessages(apiError?.code ?? "");
  const reference = apiError?.reference ?? digest;

  useEffect(() => {
    console.error(error);
    // An error with a digest happened on the server, which has reported it (src/instrumentation.ts).
    if (!digest) reportBrowserError(error, "boundary");
  }, [error, digest]);

  return (
    <PageShell>
      <Card role="alert" className="items-center gap-3 px-6 py-16 text-center">
        <span className="grid size-11 place-items-center rounded-full bg-red-50 text-red-600">
          <TriangleAlert className="size-5" strokeWidth={1.75} aria-hidden />
        </span>
        <h1 className="text-lg font-medium">{t(messages.title)}</h1>
        <p className="max-w-md text-sm text-muted-foreground">{t(messages.text)}</p>
        {reference && (
          <p className="font-mono text-xs text-muted-foreground">
            {t("error.reference", { digest: reference })}
          </p>
        )}
        {apiError?.code === "account_disabled" ? (
          // A blocked account cannot use any page, so retrying would fail the same way.
          <form action={logout} className="mt-2">
            <Button type="submit" className="h-9 px-3 font-normal">
              {t("topbar.signOut")}
            </Button>
          </form>
        ) : (
          <div className="mt-2 flex flex-wrap justify-center gap-2">
            <Button onClick={() => retry()} className="h-9 gap-2 px-3 font-normal">
              <RotateCw className="size-4" aria-hidden />
              {t("error.retry")}
            </Button>
            <Link
              href="/"
              className={cn(buttonVariants({ variant: "outline" }), "h-9 px-3 font-normal")}
            >
              {t("common.backToDashboard")}
            </Link>
          </div>
        )}
      </Card>
    </PageShell>
  );
}
