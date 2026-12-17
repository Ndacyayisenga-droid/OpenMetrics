"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { ArrowRight, CircleCheck, LoaderCircle } from "lucide-react";
import type { Schemas } from "@openmetrics/api-client";
import { buttonVariants } from "@/components/ui/button";
import { checkInstallation } from "@/lib/data/onboarding-actions";
import { formatDateTime, t } from "@/lib/messages";
import { withSite } from "@/lib/search-params";
import { cn } from "@/lib/utils";

/** How often the status is checked while waiting. Each check is one light API call. */
export const CHECK_MS = 5_000;

/**
 * Waits for the site's first event: checks the installation status while the tab is visible, until an event has
 * arrived, then links to the dashboard. `initial` is the server's status; null (not readable) counts as waiting.
 */
export function InstallationCheck({ siteId, initial }: { siteId: string; initial: Schemas["Installation"] | null }) {
  const [installation, setInstallation] = useState(initial);
  const firstEventAt = installation?.first_event_at ?? null;
  const received = Boolean(firstEventAt) || (installation != null && installation.status !== "waiting_for_events");

  useEffect(() => {
    if (received) return;
    let stopped = false;
    const check = async () => {
      if (document.hidden) return;
      const next = await checkInstallation(siteId).catch(() => null);
      if (!stopped) setInstallation(next);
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
  );
}
