"use client";

import { useState } from "react";
import { usePathname } from "next/navigation";
import { Bell, CalendarDays, ChevronDown, Globe } from "lucide-react";
import { Avatar, AvatarFallback } from "@/components/ui/avatar";
import { Button } from "@/components/ui/button";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuRadioGroup,
  DropdownMenuRadioItem,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { useSites } from "@/components/common/SitesProvider";
import { MobileNav } from "@/components/layout/MobileNav";
import type { CurrentUser } from "@/lib/data/types";
import { t, type MessageKey } from "@/lib/messages";

const ranges: { value: string; labelKey: MessageKey }[] = [
  { value: "7", labelKey: "topbar.range.7" },
  { value: "30", labelKey: "topbar.range.30" },
  { value: "90", labelKey: "topbar.range.90" },
];

/** Pages whose data depends on the selected date range. */
const RANGE_PAGES = ["/", "/events", "/goals", "/reports"];

const pillClass =
  "h-9 gap-2 rounded-lg border border-border bg-card px-3 text-sm font-normal text-foreground hover:bg-muted";

export function TopBar({ user }: { user: Pick<CurrentUser, "initial"> }) {
  const pathname = usePathname();
  const { sites, selected, select } = useSites();
  const [range, setRange] = useState("30");
  const rangeLabel = ranges.find((r) => r.value === range)?.labelKey ?? "topbar.range.30";

  return (
    <header className="flex items-center justify-between gap-4 border-b border-border/70 px-4 py-4 sm:px-6 lg:px-10 compact:py-3">
      <div className="flex min-w-0 items-center gap-2">
        <MobileNav />
        <DropdownMenu>
          <DropdownMenuTrigger
            render={<Button variant="outline" className={`${pillClass} min-w-0 shrink sm:w-64 sm:justify-between`} />}
          >
            <span className="flex min-w-0 items-center gap-2.5">
              <Globe className="hidden size-4 shrink-0 text-muted-foreground sm:block" aria-hidden />
              {/* The accessible name keeps the visible site name (WCAG 2.5.3, label in name). */}
              <span className="sr-only">{t("topbar.selectSite")}: </span>
              <span className="truncate">{selected}</span>
            </span>
            <ChevronDown className="size-3.5 text-muted-foreground" aria-hidden />
          </DropdownMenuTrigger>
          <DropdownMenuContent>
            <DropdownMenuRadioGroup value={selected} onValueChange={(v: string) => select(v)}>
              {sites.map((s) => (
                <DropdownMenuRadioItem key={s.domain} value={s.domain}>
                  {s.domain}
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

        <Avatar className="size-8" aria-label={t("topbar.account")}>
          <AvatarFallback className="bg-linear-to-br from-violet-500 to-indigo-500 text-sm text-white">
            {user.initial}
          </AvatarFallback>
        </Avatar>
      </div>
    </header>
  );
}
