"use client";

import { useEffect, useState } from "react";
import { MetricInfo } from "@/components/common/MetricInfo";
import { refreshVisitorsNow } from "@/lib/data/realtime-actions";
import { formatNumber, t } from "@/lib/messages";

/** How often the count refreshes. The API caches it for up to 10 seconds and asks for no more than one call per 10. */
export const REFRESH_MS = 15_000;

/**
 * Visitors now: distinct visitors in the last five minutes of the environment (production if omitted), refreshed while
 * the tab is visible. `initial` is the server's count; null shows a dash until a refresh reads one.
 */
export function VisitorsNow({
  siteId,
  environment,
  initial,
}: {
  siteId: string;
  environment?: string;
  initial: number | null;
}) {
  const [count, setCount] = useState(initial);

  useEffect(() => {
    let stopped = false;
    const refresh = async () => {
      if (document.hidden) return;
      const next = await refreshVisitorsNow(siteId, environment).catch(() => null);
      if (!stopped) setCount(next);
    };
    const timer = setInterval(refresh, REFRESH_MS);
    document.addEventListener("visibilitychange", refresh);
    return () => {
      stopped = true;
      clearInterval(timer);
      document.removeEventListener("visibilitychange", refresh);
    };
  }, [siteId, environment]);

  return (
    <p className="flex items-center gap-2 rounded-full border border-border bg-card px-3 py-1 text-[13px] whitespace-nowrap">
      <span className="relative flex size-2" aria-hidden>
        {count ? <span className="absolute inline-flex size-full animate-ping rounded-full bg-violet-500 opacity-40" /> : null}
        <span className="relative inline-flex size-2 rounded-full bg-violet-500" />
      </span>
      <span className="font-medium tabular-nums">{count === null ? "–" : formatNumber(count)}</span>
      <span className="text-muted-foreground">{t("visitorsNow.label")}</span>
      <MetricInfo ids={["visitors-now"]} label={t("glossary.visitors-now.term")} note={t("visitorsNow.refresh")} className="-mr-1.5" />
    </p>
  );
}
