import type { Metadata } from "next";
import Link from "next/link";
import { PageShell } from "@/components/common/PageHeader";
import { buttonVariants } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { t } from "@/lib/messages";
import { cn } from "@/lib/utils";

export const metadata: Metadata = {
  title: t("notFound.title"),
};

/** 404 page for unknown URLs, rendered inside the root layout. */
export default function NotFound() {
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
