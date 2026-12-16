"use client";

import { useState, useTransition } from "react";
import { useQueryState } from "nuqs";
import { usePathname, useRouter } from "next/navigation";
import { Bell, CalendarDays, ChevronDown, Globe, LogOut } from "lucide-react";
import { Avatar, AvatarFallback } from "@/components/ui/avatar";
import { Button } from "@/components/ui/button";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuGroup,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuRadioGroup,
  DropdownMenuRadioItem,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { MobileNav } from "@/components/layout/MobileNav";
import { logout } from "@/lib/auth/actions";
import type { CurrentUser, SiteOption } from "@/lib/data/types";
import { siteParser, withSite } from "@/lib/search-params";
import { t, type MessageKey } from "@/lib/messages";

const ranges: { value: string; labelKey: MessageKey }[] = [
  { value: "7", labelKey: "topbar.range.7" },
  { value: "30", labelKey: "topbar.range.30" },
  { value: "90", labelKey: "topbar.range.90" },
];

/** `/websites/{id}/settings`, the settings page of one site. */
const SITE_SETTINGS_RE = /^\/websites\/([^/]+)\/settings$/;

/** Pages whose data depends on the selected date range. */
const RANGE_PAGES = ["/", "/events", "/goals", "/reports"];

const pillClass =
  "h-9 gap-2 rounded-lg border border-border bg-card px-3 text-sm font-normal text-foreground hover:bg-muted";

/**
 * The site picker, the date range and the account menu. The selected site is the `site` URL parameter; without
 * one, or with one that names no site of the organization, the first site is shown, as the pages do.
 */
export function TopBar({
  user,
  sites,
}: {
  user: Pick<CurrentUser, "fullName" | "email" | "initial">;
  sites: SiteOption[];
}) {
  const pathname = usePathname();
  const [signingOut, startSignOut] = useTransition();
  const [site, setSite] = useQueryState("site", siteParser);
  const router = useRouter();
  // On a website's settings page the picker shows that site, and choosing another opens its settings.
  const settingsOf = SITE_SETTINGS_RE.exec(pathname)?.[1];
  const choose = (id: string) =>
    settingsOf && settingsOf !== id ? router.push(withSite(`/websites/${id}/settings`, id)) : void setSite(id);
  const selected = sites.find((s) => s.id === (settingsOf ?? site)) ?? sites[0];
  const [range, setRange] = useState("30");
  const rangeLabel = ranges.find((r) => r.value === range)?.labelKey ?? "topbar.range.30";

  return (
    <header className="flex items-center justify-between gap-4 border-b border-border/70 px-4 py-4 sm:px-6 lg:px-10 compact:py-3">
      <div className="flex min-w-0 items-center gap-2">
        <MobileNav />
        <DropdownMenu>
          <DropdownMenuTrigger
            disabled={sites.length === 0}
            render={<Button variant="outline" className={`${pillClass} min-w-0 shrink sm:w-64 sm:justify-between`} />}
          >
            <span className="flex min-w-0 items-center gap-2.5">
              <Globe className="hidden size-4 shrink-0 text-muted-foreground sm:block" aria-hidden />
              {/* The accessible name keeps the visible site name (WCAG 2.5.3, label in name). */}
              <span className="sr-only">{t("topbar.selectSite")}: </span>
              <span className="truncate">{selected?.label ?? t("topbar.noSites")}</span>
            </span>
            <ChevronDown className="size-3.5 text-muted-foreground" aria-hidden />
          </DropdownMenuTrigger>
          <DropdownMenuContent>
            <DropdownMenuRadioGroup value={selected?.id ?? ""} onValueChange={(v: string) => choose(v)}>
              {sites.map((s) => (
                <DropdownMenuRadioItem key={s.id} value={s.id} closeOnClick>
                  {s.label}
                </DropdownMenuRadioItem>
              ))}
            </DropdownMenuRadioGroup>
          </DropdownMenuContent>
        </DropdownMenu>
      </div>

      <div className="flex shrink-0 items-center gap-2 sm:gap-4">
        {RANGE_PAGES.includes(pathname) && (
          <DropdownMenu>
            <DropdownMenuTrigger render={<Button variant="outline" className={pillClass} />}>
              <CalendarDays className="size-4 text-muted-foreground" aria-hidden />
              {/* sr-only below sm so the icon-only button still has a name. */}
              <span className="sr-only sm:not-sr-only">{t(rangeLabel)}</span>
              <ChevronDown className="size-3.5 text-muted-foreground" aria-hidden />
            </DropdownMenuTrigger>
            <DropdownMenuContent align="end" className="w-40">
              <DropdownMenuRadioGroup value={range} onValueChange={(v: string) => setRange(v)}>
                {ranges.map((r) => (
                  <DropdownMenuRadioItem key={r.value} value={r.value}>
                    {t(r.labelKey)}
                  </DropdownMenuRadioItem>
                ))}
              </DropdownMenuRadioGroup>
            </DropdownMenuContent>
          </DropdownMenu>
        )}

        <Button variant="ghost" size="icon" className="size-9 rounded-full" aria-label={t("topbar.notifications")}>
          <Bell className="size-[18px] text-foreground/80" strokeWidth={1.75} />
        </Button>

        <DropdownMenu>
          <DropdownMenuTrigger
            render={<Button variant="ghost" className="h-9 gap-2 rounded-full px-1 font-normal sm:pr-3" />}
          >
            <Avatar className="size-8" aria-hidden>
              <AvatarFallback className="bg-linear-to-br from-violet-500 to-indigo-500 text-sm text-white">
                {user.initial}
              </AvatarFallback>
            </Avatar>
            {/* Named by its content, the visible name included (WCAG 2.5.3); below sm the name is sr-only. */}
            <span className="sr-only">{t("topbar.accountMenuFor")}</span>{" "}
            <span className="sr-only max-w-40 truncate text-sm sm:not-sr-only">{user.fullName}</span>
          </DropdownMenuTrigger>
          <DropdownMenuContent align="end" className="w-60">
            <DropdownMenuGroup>
              <DropdownMenuLabel className="flex flex-col gap-0.5">
                <span className="truncate text-sm font-medium text-foreground">{user.fullName}</span>
                <span className="truncate text-xs font-normal text-muted-foreground">{user.email}</span>
              </DropdownMenuLabel>
            </DropdownMenuGroup>
            <DropdownMenuSeparator />
            <DropdownMenuItem disabled={signingOut} onClick={() => startSignOut(() => logout())}>
              <LogOut aria-hidden />
              {t("topbar.signOut")}
            </DropdownMenuItem>
          </DropdownMenuContent>
        </DropdownMenu>
      </div>
    </header>
  );
}
