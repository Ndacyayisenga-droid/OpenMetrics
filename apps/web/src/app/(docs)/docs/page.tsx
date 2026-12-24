import type { Metadata } from "next";
import Link from "next/link";
import { DOCS_PAGES } from "@/components/docs/pages";
import { t } from "@/lib/messages";

export const metadata: Metadata = { title: t("docs.title") };

export default function DocsHome() {
  return (
    <div className="flex flex-col gap-8">
      <div>
        <h1 className="text-[28px] leading-tight font-medium">{t("docs.title")}</h1>
        <p className="mt-2 text-[15px] text-muted-foreground">{t("docs.subtitle")}</p>
      </div>
      <ul className="grid gap-4 sm:grid-cols-2">
        {DOCS_PAGES.map((page) => (
          <li key={page.href}>
            <Link
              href={page.href}
              className="flex h-full flex-col gap-1.5 rounded-xl bg-card p-5 ring-1 ring-foreground/10 hover:ring-violet-300 focus-visible:ring-3 focus-visible:ring-ring/50 focus-visible:outline-none"
            >
              <span className="font-medium">{t(page.title)}</span>
              <span className="text-sm text-muted-foreground">{t(page.summary)}</span>
            </Link>
          </li>
        ))}
      </ul>
    </div>
  );
}
