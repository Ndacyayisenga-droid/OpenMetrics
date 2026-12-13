import Link from "next/link";
import { Hourglass } from "lucide-react";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { buttonVariants } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { t } from "@/lib/messages";
import { cn } from "@/lib/utils";

export function ComingSoon({ title, subtitle }: { title: string; subtitle: string }) {
  return (
    <PageShell>
      <PageHeader title={title} subtitle={subtitle} />
      <Card className="items-center gap-3 px-6 py-16 text-center">
        <span className="grid size-11 place-items-center rounded-full bg-violet-50 text-violet-500">
          <Hourglass className="size-5" strokeWidth={1.5} aria-hidden />
        </span>
        <h2 className="text-base font-medium">{t("common.comingSoon")}</h2>
        <p className="max-w-sm text-sm text-muted-foreground">{t("common.comingSoonText")}</p>
        <Link href="/" className={cn(buttonVariants({ variant: "outline" }), "mt-2 h-9 px-3 font-normal")}>
          {t("common.backToDashboard")}
        </Link>
      </Card>
    </PageShell>
  );
}
