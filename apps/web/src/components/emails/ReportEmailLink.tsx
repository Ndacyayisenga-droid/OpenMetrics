"use client";

import { useEffect, useState, useTransition } from "react";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { confirmReportEmails, unsubscribeReportEmails, type ReportEmailResult } from "@/lib/data/report-email-actions";
import { t, type MessageKey } from "@/lib/messages";

type Kind = "confirm" | "unsubscribe";

const TEXT: Record<Kind, { title: MessageKey; text: MessageKey; button: MessageKey; done: MessageKey }> = {
  confirm: {
    title: "reportEmails.confirmTitle",
    text: "reportEmails.confirmText",
    button: "reportEmails.confirmButton",
    done: "reportEmails.confirmed",
  },
  unsubscribe: {
    title: "reportEmails.unsubscribeTitle",
    text: "reportEmails.unsubscribeText",
    button: "reportEmails.unsubscribeButton",
    done: "reportEmails.unsubscribed",
  },
};

const FREQUENCY: Record<string, MessageKey> = {
  daily: "reportEmails.daily",
  weekly: "reportEmails.weekly",
  monthly: "reportEmails.monthly",
};

/** The token of a `#token=…` fragment, or an empty string. */
export function tokenOf(hash: string): string {
  return new URLSearchParams(hash.replace(/^#/, "")).get("token") ?? "";
}

/**
 * The page behind a link in a report email. The token comes in the URL fragment, which the browser never sends to a
 * server; the page takes it out of the address bar, and acts only when the button is pressed, so a mail scanner that
 * opens links does not confirm or unsubscribe anyone.
 */
export function ReportEmailLink({ kind }: { kind: Kind }) {
  const text = TEXT[kind];
  const [token, setToken] = useState<string | null>(null);
  const [result, setResult] = useState<ReportEmailResult | null>(null);
  const [pending, startTransition] = useTransition();

  useEffect(() => {
    // Read once on load, then out of the address bar and the history entry.
    // eslint-disable-next-line react-hooks/set-state-in-effect -- the fragment exists only in the browser
    setToken(tokenOf(window.location.hash));
    if (window.location.hash) {
      window.history.replaceState(null, "", window.location.pathname + window.location.search);
    }
  }, []);

  function act() {
    if (!token || pending) return;
    startTransition(async () => {
      setResult(await (kind === "confirm" ? confirmReportEmails(token) : unsubscribeReportEmails(token)));
    });
  }

  return (
    <Card className="w-full max-w-md gap-5 px-6 py-8">
      <div className="flex flex-col gap-2 text-center">
        <p className="text-sm font-medium text-violet-600">{t("app.name")}</p>
        <h1 className="text-xl font-medium">{t(text.title)}</h1>
      </div>
      {result?.ok ? (
        <p role="status" className="rounded-lg bg-emerald-50 px-3 py-2 text-center text-sm text-emerald-800">
          {t(text.done, {
            email: result.subscription.email,
            frequency: t(FREQUENCY[result.subscription.frequency] ?? "reportEmails.weekly"),
            report: result.subscription.report_name,
            site: result.subscription.site_name,
          })}
        </p>
      ) : token === "" ? (
        <p role="alert" className="rounded-lg bg-destructive/10 px-3 py-2 text-sm text-destructive">
          {t("reportEmails.unknownLink")}
        </p>
      ) : (
        <>
          <p className="text-center text-sm text-muted-foreground">{t(text.text)}</p>
          {result && !result.ok && (
            <p role="alert" className="rounded-lg bg-destructive/10 px-3 py-2 text-sm text-destructive">
              {t(result.error)}
            </p>
          )}
          {/* violet-600: white text on the primary colour (#8b5cf6) misses the 4.5:1 contrast for small text. */}
          <Button
            type="button"
            onClick={act}
            disabled={token === null || pending}
            className="h-10 bg-violet-600 hover:bg-violet-700"
          >
            {pending ? t("reportEmails.working") : t(text.button)}
          </Button>
        </>
      )}
    </Card>
  );
}
