import Link from "next/link";
import { CalendarX } from "lucide-react";
import { PageShell } from "@/components/common/PageHeader";
import { buttonVariants } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import type { DashboardRange } from "@/lib/data/types";
import { formatLongDate, formatShortDate, t } from "@/lib/messages";
import { withSite } from "@/lib/search-params";
import { cn } from "@/lib/utils";

/** "Dec 2 – Dec 31, 2026 · times in Europe/Berlin", with one date for a range of one day. */
export function rangeCaption({ from, to, timezone }: DashboardRange): string {
  const dates = from === to ? formatLongDate(from) : `${formatShortDate(from)} – ${formatLongDate(to)}`;
  return t("dashboard.range", { dates, timezone });
}

/** Shown instead of a stats page for a range the stats API refuses, with a way back to the default range. */
export function InvalidRange({ path, selected }: { path: string; selected: string | null }) {
  return (
    <PageShell>
      <Card role="alert" className="items-center gap-3 px-6 py-16 text-center">
        <span className="grid size-11 place-items-center rounded-full bg-muted text-muted-foreground">
          <CalendarX className="size-5" strokeWidth={1.75} aria-hidden />
        </span>
        <h1 className="text-lg font-medium">{t("dashboard.invalidRange.title")}</h1>
        <p className="max-w-md text-sm text-muted-foreground">{t("dashboard.invalidRange.text")}</p>
        <Link
          href={withSite(path, selected)}
          className={cn(buttonVariants(), "mt-2 h-9 bg-violet-600 px-3 font-normal text-white hover:bg-violet-700")}
        >
          {t("dashboard.invalidRange.action")}
        </Link>
      </Card>
    </PageShell>
  );
}
