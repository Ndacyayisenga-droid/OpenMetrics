"use client";

import { useState } from "react";
import Link from "next/link";
import { Ellipsis, Plus, Trash2 } from "lucide-react";
import { AddWebsiteDialog } from "@/components/websites/AddWebsiteDialog";
import { RemoveWebsiteDialog } from "@/components/websites/RemoveWebsiteDialog";
import { SitePreview } from "@/components/websites/SitePreview";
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
import { withSite } from "@/lib/search-params";
import { formatLongDate, formatNumber, t, type MessageKey } from "@/lib/messages";
import { cn } from "@/lib/utils";

const primaryBtn = "h-9 bg-violet-600 font-normal text-white hover:bg-violet-700";

const installationBadges: Record<Website["installation"], { labelKey: MessageKey; className: string }> = {
  receiving: { labelKey: "websitesPage.installation.receiving", className: "bg-emerald-50 text-emerald-700" },
  waiting_for_events: { labelKey: "websitesPage.installation.waiting", className: "bg-amber-50 text-amber-800" },
  no_recent_events: { labelKey: "websitesPage.installation.noRecent", className: "bg-muted text-muted-foreground" },
  unknown: { labelKey: "websitesPage.installation.unknown", className: "bg-muted text-muted-foreground" },
};

function WebsiteCard({ site, canRemove }: { site: Website; canRemove: boolean }) {
  const [removing, setRemoving] = useState(false);
  const badge = installationBadges[site.installation];
  return (
    <Card className="flex-col gap-6 p-5 sm:flex-row sm:items-center">
      <SitePreview
        label={t("websitesPage.previewLabel", { domain: site.label })}
        className="aspect-[8/5] w-full shrink-0 rounded-lg ring-1 ring-border sm:w-44"
      />
      <div className="flex min-w-0 flex-1 flex-col gap-4">
        <div>
          <div className="flex flex-wrap items-center gap-2.5">
            <h2 className="truncate text-base font-medium">{site.label}</h2>
            <Badge className={cn("h-5 rounded-full px-2 text-xs font-normal", badge.className)}>{t(badge.labelKey)}</Badge>
          </div>
          <p className="mt-1 text-[13px] text-muted-foreground">
            {site.name !== site.label && <>{site.name} · </>}
            {t("websitesPage.added", { date: formatLongDate(site.addedOn) })}
            {site.eventsThisMonth !== null && <> · {t("websitesPage.eventsThisMonth", { count: formatNumber(site.eventsThisMonth) })}</>}
          </p>
        </div>
        <div className="flex items-center gap-2">
          {site.installation === "waiting_for_events" ? (
            <Link href={withSite("/onboarding", site.id)} className={cn(buttonVariants(), primaryBtn, "px-3")}>
              {t("websitesPage.finishSetup")}
            </Link>
          ) : (
            <Link href={withSite("/", site.id)} className={cn(buttonVariants(), primaryBtn, "px-3")}>
              {t("websitesPage.viewAnalytics")}
            </Link>
          )}
          <Link
            href={withSite(`/websites/${site.id}/settings`, site.id)}
            className={cn(buttonVariants({ variant: "outline" }), "h-9 px-3 font-normal")}
          >
            {t("websitesPage.settings")}
          </Link>
          {canRemove && (
            <DropdownMenu>
              <DropdownMenuTrigger
                render={
                  <Button
                    variant="outline"
                    size="icon"
                    className="size-9"
                    aria-label={t("websitesPage.moreFor", { domain: site.label })}
                  />
                }
              >
                <Ellipsis className="size-4" />
              </DropdownMenuTrigger>
              <DropdownMenuContent align="end" className="w-44">
                <DropdownMenuItem variant="destructive" onClick={() => setRemoving(true)}>
                  <Trash2 className="size-4" />
                  {t("websitesPage.remove")}
                </DropdownMenuItem>
              </DropdownMenuContent>
            </DropdownMenu>
          )}
          {canRemove && <RemoveWebsiteDialog site={site} open={removing} onOpenChange={setRemoving} />}
        </div>
      </div>
    </Card>
  );
}

/**
 * The organization's websites with their installation status; adding and removing go through the API, and are offered
 * only to the roles that may (owners and admins add, owners remove).
 */
export function WebsitesView({
  sites,
  canAdd,
  canRemove,
}: {
  sites: Website[];
  /** Whether the caller's role may add websites (`roleAccess().canManageSite`). */
  canAdd: boolean;
  /** Whether the caller's role may remove websites (`roleAccess().canManageOrganization`). */
  canRemove: boolean;
}) {
  const isEmpty = sites.length === 0;
  const existing = sites.map((site) => site.label);

  return (
    <>
      <PageHeader
        title={t("websitesPage.title")}
        subtitle={t("websitesPage.subtitle")}
        actions={
          canAdd && (
            <AddWebsiteDialog
              existing={existing}
              trigger={
                <Button className={primaryBtn}>
                  <Plus className="size-4" aria-hidden />
                  {t("websitesPage.add")}
                </Button>
              }
            />
          )
        }
      />

      <section className="grid gap-5 xl:grid-cols-2">
        {sites.map((site) => (
          <WebsiteCard key={site.id} site={site} canRemove={canRemove} />
        ))}

        {/* Doubles as the empty state when no website has been added yet. */}
        {(canAdd || isEmpty) && (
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
              {!canAdd ? t("websitesPage.addForbidden") : isEmpty ? t("empty.noWebsites.text") : t("websitesPage.addAnotherText")}
            </p>
            {canAdd && (
              <AddWebsiteDialog
                existing={existing}
                trigger={<Button className={cn(primaryBtn, "mt-3 px-4")}>{t("websitesPage.add")}</Button>}
              />
            )}
          </div>
        )}
      </section>
    </>
  );
}
