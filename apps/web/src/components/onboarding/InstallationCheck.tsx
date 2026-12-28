"use client";

import Link from "next/link";
import { useEffect, useState, type ReactNode } from "react";
import { ArrowRight, CircleCheck, LoaderCircle } from "lucide-react";
import type { Schemas } from "@openmetrics/api-client";
import { buttonVariants } from "@/components/ui/button";
import { checkInstallation, recentRejections, type Rejection } from "@/lib/data/onboarding-actions";
import { formatDateTime, t, type MessageKey } from "@/lib/messages";
import { withSite } from "@/lib/search-params";
import { cn } from "@/lib/utils";

/** How often the status is checked while waiting. Each check is one light API call. */
export const CHECK_MS = 5_000;

/** The next steps after the first event: where each one is done, relative to the site. */
const NEXT_STEPS: { label: MessageKey; text: MessageKey; href: (siteId: string) => string }[] = [
  { label: "onboarding.next.goals", text: "onboarding.next.goalsText", href: (siteId) => withSite("/goals", siteId) },
  { label: "onboarding.next.team", text: "onboarding.next.teamText", href: (siteId) => `${withSite("/settings", siteId)}&tab=team` },
  { label: "onboarding.next.privacy", text: "onboarding.next.privacyText", href: (siteId) => `${withSite("/settings", siteId)}&tab=privacy` },
];

/**
 * Waits for the site's first event: checks the installation status while the tab is visible, until an event has
 * arrived, then links to the dashboard and the next steps. `initial` is the server's status; null (not readable)
 * counts as waiting. While waiting it shows the events ingest rejected, checked with the status, and `troubleshooting`.
 */
export function InstallationCheck({
  siteId,
  initial,
  initialRejections = [],
  troubleshooting,
}: {
  siteId: string;
  initial: Schemas["Installation"] | null;
  initialRejections?: Rejection[];
  troubleshooting?: ReactNode;
}) {
  const [installation, setInstallation] = useState(initial);
  const [rejections, setRejections] = useState(initialRejections);
  const firstEventAt = installation?.first_event_at ?? null;
  const received = Boolean(firstEventAt) || (installation != null && installation.status !== "waiting_for_events");

  useEffect(() => {
    if (received) return;
    let stopped = false;
    const check = async () => {
      if (document.hidden) return;
      const [next, rejected] = await Promise.all([
        checkInstallation(siteId).catch(() => null),
        recentRejections(siteId).catch(() => null),
      ]);
      if (stopped) return;
      setInstallation(next);
      if (rejected) setRejections(rejected);
    };
    const timer = setInterval(check, CHECK_MS);
    document.addEventListener("visibilitychange", check);
    return () => {
      stopped = true;
      clearInterval(timer);
      document.removeEventListener("visibilitychange", check);
    };
  }, [siteId, received]);

  return (
    <div className="flex flex-col gap-4">
      <div role="status" className="flex flex-col gap-4">
        {received ? (
          <>
            <p className="flex items-start gap-2.5 rounded-lg bg-emerald-50 px-3.5 py-2.5 text-sm text-emerald-900 ring-1 ring-emerald-100">
              <CircleCheck className="mt-0.5 size-4 shrink-0 text-emerald-600" aria-hidden />
              {firstEventAt
                ? t("onboarding.receivedAt", { time: formatDateTime(firstEventAt) })
                : t("onboarding.received")}
            </p>
            <Link
              href={withSite("/", siteId)}
              className={cn(buttonVariants(), "h-9 w-fit bg-violet-600 px-3 font-normal text-white hover:bg-violet-700")}
            >
              {t("onboarding.toDashboard")}
              <ArrowRight className="size-4" aria-hidden />
            </Link>
          </>
        ) : (
          <p className="flex items-start gap-2.5 text-sm text-muted-foreground">
            <LoaderCircle className="mt-0.5 size-4 shrink-0 animate-spin motion-reduce:animate-none" aria-hidden />
            {t("onboarding.waiting")}
          </p>
        )}
      </div>
      {received ? (
        <NextSteps siteId={siteId} />
      ) : (
        <>
          {rejections.length > 0 && <Rejections siteId={siteId} rejections={rejections} />}
          {troubleshooting}
        </>
      )}
    </div>
  );
}

/** Events ingest rejected: the reason a site that sends events still has none. */
function Rejections({ siteId, rejections }: { siteId: string; rejections: Rejection[] }) {
  return (
    <section aria-labelledby="onboarding-rejections" className="flex flex-col gap-2 rounded-lg bg-amber-50 px-3.5 py-3 text-[13px] text-amber-950 ring-1 ring-amber-200">
      <h3 id="onboarding-rejections" className="font-medium">
        {t("onboarding.rejections.title")}
      </h3>
      <ul className="flex flex-col gap-1.5">
        {rejections.map((rejection) => (
          <li key={rejection.id}>
            <code className="font-mono text-[12px]">{rejection.code}</code>
            {" · "}
            {formatDateTime(rejection.receivedAt)} UTC
            {rejection.detail && <span className="block text-amber-900">{rejection.detail}</span>}
          </li>
        ))}
      </ul>
      <Link href={withSite("/explorer", siteId)} className="w-fit underline underline-offset-2">
        {t("onboarding.rejections.link")}
      </Link>
    </section>
  );
}

/** What to set up once events arrive. */
function NextSteps({ siteId }: { siteId: string }) {
  return (
    <section aria-labelledby="onboarding-next" className="flex flex-col gap-2">
      <h3 id="onboarding-next" className="text-sm font-medium">
        {t("onboarding.next.title")}
      </h3>
      <ul className="grid gap-2 sm:grid-cols-3">
        {NEXT_STEPS.map((step) => (
          <li key={step.label} className="rounded-lg border border-border p-3 text-[13px]">
            <Link href={step.href(siteId)} className="font-medium text-link underline underline-offset-2">
              {t(step.label)}
            </Link>
            <p className="mt-1 text-muted-foreground">{t(step.text)}</p>
          </li>
        ))}
      </ul>
    </section>
  );
}
