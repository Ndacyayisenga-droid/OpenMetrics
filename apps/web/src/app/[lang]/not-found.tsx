import type { Metadata } from "next";
import Link from "next/link";
import { PageShell } from "@/components/common/PageHeader";
import { buttonVariants } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";
import { cn } from "@/lib/utils";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return {
    title: t("notFound.title"),
  };
}

/** The 404 message with a link back to the dashboard. */
export function NotFoundContent() {
  return (
    <PageShell>
      <Card className="items-center gap-3 px-6 py-16 text-center">
        <p className="text-5xl font-medium tracking-tight text-violet-500" aria-hidden>
          {t("notFound.code")}
        </p>
        <h1 className="text-lg font-medium">{t("notFound.title")}</h1>
        <p className="max-w-md text-sm text-muted-foreground">{t("notFound.text")}</p>
        <Link
          href="/"
          className={cn(buttonVariants({ variant: "outline" }), "mt-2 h-9 px-3 font-normal")}
        >
          {t("common.backToDashboard")}
        </Link>
      </Card>
    </PageShell>
  );
}

/** 404 page for unknown URLs, outside the dashboard layout, so it brings its own `<main>`. */
export default async function NotFound() {
  await initLocale();
  return (
    <main className="flex flex-1 items-start justify-center">
      <div className="w-full max-w-3xl">
        <NotFoundContent />
      </div>
    </main>
  );
}
