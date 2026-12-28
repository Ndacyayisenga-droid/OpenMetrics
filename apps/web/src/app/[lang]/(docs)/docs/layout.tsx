import Link from "next/link";
import { DocsNav } from "@/components/docs/DocsNav";
import { SkipLink } from "@/components/layout/SkipLink";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";

/** The public documentation (src/proxy.ts lets anyone in): a header with the pages, and the page. */
export default async function DocsLayout({ children }: LayoutProps<"/[lang]/docs">) {
  await initLocale();
  return (
    <div className="flex w-full flex-col">
      <SkipLink />
      <header className="border-b border-border/70 bg-card">
        <div className="mx-auto flex w-full max-w-3xl flex-col gap-3 px-6 py-5">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <Link href="/docs" className="rounded-sm font-medium focus-visible:ring-3 focus-visible:ring-ring/50 focus-visible:outline-none">
              {t("docs.home")}
            </Link>
            <Link
              href="/"
              className="rounded-sm text-sm text-violet-700 underline-offset-2 hover:underline focus-visible:ring-3 focus-visible:ring-ring/50 focus-visible:outline-none"
            >
              {t("docs.toDashboard")}
            </Link>
          </div>
          <DocsNav />
        </div>
      </header>
      <main id="main" tabIndex={-1} className="mx-auto w-full max-w-3xl px-6 pt-10 pb-16 outline-none">
        {children}
      </main>
    </div>
  );
}
