import Link from "next/link";
import { getQuotaNotice, type QuotaNotice } from "@/lib/data/quota";
import { formatLongDate, t } from "@/lib/messages";
import { cn } from "cn";

/** The quota banner's text for a notice. */
export function quotaMessage(notice: QuotaNotice): string {
  const scope = t(`quotaBanner.scope.${notice.scope}`);
  switch (notice.state) {
    case "soft":
      return t("quotaBanner.soft", {
        percent: String(notice.allowance ? Math.floor((notice.events * 100) / notice.allowance) : 100),
        scope,
      });
    case "grace":
      return t("quotaBanner.grace", { scope, date: formatLongDate(notice.graceEndsAt ?? "") });
    case "hard":
      return t("quotaBanner.hard", { scope, date: formatLongDate(notice.refusedUntil ?? "") });
  }
}

/** Shows a notice above every dashboard page (docs/ARCHITECTURE.md section 11.3). */
export function QuotaNoticeBanner({ notice }: { notice: QuotaNotice }) {
  return (
    <div
      role="status"
      className={cn(
        "flex flex-wrap items-center gap-x-3 gap-y-1 border-b px-4 py-2.5 text-sm sm:px-6 lg:px-10",
        notice.state === "hard"
          ? "border-red-300 bg-red-50 text-red-900 dark:border-red-900 dark:bg-red-950/40 dark:text-red-100"
          : "border-amber-300 bg-amber-50 text-amber-900 dark:border-amber-900 dark:bg-amber-950/40 dark:text-amber-100",
      )}
    >
      <p>{quotaMessage(notice)}</p>
      <Link href="/billing" className="font-medium underline underline-offset-2">
        {t("quotaBanner.link")}
      </Link>
    </div>
  );
}

/** Loads the current organization's quota and shows its notice, if any. Render inside <Suspense>. */
export async function QuotaBanner() {
  const notice = await getQuotaNotice();
  return notice ? <QuotaNoticeBanner notice={notice} /> : null;
}
