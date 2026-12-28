import type { Metadata } from "next";
import { Suspense } from "react";
import { cookies } from "next/headers";
import { Link2Off } from "lucide-react";
import { PageSkeleton } from "@/components/common/PageSkeleton";
import { SharedDashboardView } from "@/components/share/SharedDashboardView";
import { SharePasswordForm } from "@/components/share/SharePasswordForm";
import { loadSharedDashboard } from "@/lib/data/shared-dashboards";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";
import { GRANT_COOKIE, sharedRange, toSharedView } from "@/lib/shared-dashboard";

// The token is the address of the page: keep it out of Referer headers and search engines.
export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return {
    title: t("share.pageTitle"),
    referrer: "no-referrer",
    robots: { index: false, follow: false },
  };
}

/** A shared dashboard link (feature A19): the views the link shares, read-only, for anyone with the link. */
export default async function SharePage({ params, searchParams }: PageProps<"/[lang]/share/[token]">) {
  await initLocale();
  return (
    <Suspense fallback={<PageSkeleton stats={4} />}>
      <Shared params={params} searchParams={searchParams} />
    </Suspense>
  );
}

async function Shared({ params, searchParams }: PageProps<"/[lang]/share/[token]">) {
  const [{ token }, { range: requested }, jar] = await Promise.all([params, searchParams, cookies()]);
  const range = sharedRange(requested);
  const result = await loadSharedDashboard(token, range, jar.get(GRANT_COOKIE)?.value);
  switch (result.state) {
    case "ready":
      return <SharedDashboardView view={toSharedView(result.dashboard)} range={range} />;
    case "password":
      return <SharePasswordForm token={token} siteName={result.siteName} />;
    case "gone":
      return <Notice title={t("share.goneTitle")} text={t("share.gone")} />;
    case "limited":
      return <Notice title={t("share.limitedTitle")} text={t("share.limited")} />;
    case "failed":
      return <Notice title={t("share.failedTitle")} text={t("share.failed")} />;
  }
}

function Notice({ title, text }: { title: string; text: string }) {
  return (
    <div role="alert" className="flex flex-col items-center gap-2 px-4 py-16 text-center">
      <span className="mb-1 grid size-10 place-items-center rounded-full bg-muted text-muted-foreground">
        <Link2Off className="size-5" strokeWidth={1.75} aria-hidden />
      </span>
      <h1 className="text-lg font-medium">{title}</h1>
      <p className="max-w-sm text-sm text-muted-foreground">{text}</p>
    </div>
  );
}
