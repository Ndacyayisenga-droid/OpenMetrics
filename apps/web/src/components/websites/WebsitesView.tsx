"use client";

import Link from "next/link";
import { Ellipsis, Plus, Trash2 } from "lucide-react";
import { AddWebsiteDialog } from "@/components/websites/AddWebsiteDialog";
import { SitePreview } from "@/components/websites/SitePreview";
import { useSites } from "@/components/common/SitesProvider";
import { PageHeader } from "@/components/common/PageHeader";
import { Badge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import type { Website } from "@/lib/data/types";
import { formatCompact, formatLongDate, t } from "@/lib/messages";
import { cn } from "@/lib/utils";

const primaryBtn = "h-9 bg-violet-600 font-normal text-white hover:bg-violet-700";

function WebsiteCard({ site }: { site: Website }) {
  const { remove, select } = useSites();
  return (
    <Card className="flex-col gap-6 p-5 sm:flex-row sm:items-center">
      <SitePreview
        label={t("websitesPage.previewLabel", { domain: site.domain })}
        className="aspect-[8/5] w-full shrink-0 rounded-lg ring-1 ring-border sm:w-44"
      />
      <div className="flex min-w-0 flex-1 flex-col gap-4">
        <div>
          <div className="flex items-center gap-2.5">
            <h2 className="truncate text-base font-medium">{site.domain}</h2>
            {site.active && (
              <Badge className="h-5 rounded-full bg-emerald-50 px-2 text-xs font-normal text-emerald-700">
                {t("websitesPage.active")}
              </Badge>
            )}
          </div>
          <p className="mt-1 text-[13px] text-muted-foreground">
            {t("websitesPage.added", { date: formatLongDate(site.addedOn) })} ·{" "}
            {t("websitesPage.events", { count: formatCompact(site.events) })}
          </p>
        </div>
        <div className="flex items-center gap-2">
          <Link href="/" onClick={() => select(site.domain)} className={cn(buttonVariants(), primaryBtn, "px-3")}>
            {t("websitesPage.viewAnalytics")}
          </Link>
          <Link href="/settings" className={cn(buttonVariants({ variant: "outline" }), "h-9 px-3 font-normal")}>
            {t("websitesPage.settings")}
          </Link>
          <DropdownMenu>
            <DropdownMenuTrigger
              render={<Button variant="outline" size="icon" className="size-9" aria-label={t("websitesPage.more")} />}
            >
              <Ellipsis className="size-4" />
            </DropdownMenuTrigger>
            <DropdownMenuContent align="end" className="w-44">
              <DropdownMenuItem variant="destructive" onClick={() => remove(site.domain)}>
                <Trash2 className="size-4" />
                {t("websitesPage.remove")}
              </DropdownMenuItem>
            </DropdownMenuContent>
          </DropdownMenu>
        </div>
      </div>
    </Card>
  );
}

export function WebsitesView() {
  const { sites } = useSites();
  const isEmpty = sites.length === 0;

  return (
    <>
      <PageHeader
        title={t("websitesPage.title")}
        subtitle={t("websitesPage.subtitle")}
        actions={
          <AddWebsiteDialog
            trigger={
              <Button className={primaryBtn}>
                <Plus className="size-4" aria-hidden />
                {t("websitesPage.add")}
              </Button>
            }
          />
        }
      />

      <section className="grid gap-5 xl:grid-cols-2">
        {sites.map((site) => (
          <WebsiteCard key={site.domain} site={site} />
        ))}

        {/* Doubles as the empty state when no website has been added yet. */}
        <div
          className={cn(
            "flex min-h-48 flex-col items-center justify-center gap-2 rounded-xl border border-dashed border-violet-200 bg-card/60 p-8 text-center",
            isEmpty && "min-h-72 xl:col-span-2",
          )}
        >
          <span className="mb-2 grid size-10 place-items-center rounded-full border border-violet-300 text-violet-500">
            <Plus className="size-5" strokeWidth={1.5} aria-hidden />
          </span>
          <h2 className="text-base font-medium">
            {isEmpty ? t("empty.noWebsites.title") : t("websitesPage.addAnother")}
          </h2>
          <p className="max-w-sm text-[13px] text-muted-foreground">
            {isEmpty ? t("empty.noWebsites.text") : t("websitesPage.addAnotherText")}
          </p>
          <AddWebsiteDialog
            trigger={<Button className={cn(primaryBtn, "mt-3 px-4")}>{t("websitesPage.add")}</Button>}
          />
        </div>
      </section>
    </>
  );
}
