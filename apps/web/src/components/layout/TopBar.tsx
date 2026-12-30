"use client";

import { useTransition } from "react";
import { useQueryState } from "nuqs";
import { usePathname, useRouter } from "next/navigation";
import { ChevronDown, Globe, LogOut } from "lucide-react";
import { Avatar, AvatarFallback, AvatarImage } from "@/components/ui/avatar";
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
import { NotificationCentre } from "@/components/layout/NotificationCentre";
import { OrganizationSwitcher } from "@/components/layout/OrganizationSwitcher";
import { ComparePicker } from "@/components/layout/ComparePicker";
import { EnvironmentPicker } from "@/components/layout/EnvironmentPicker";
import { RangePicker } from "@/components/layout/RangePicker";
import { logout } from "@/lib/auth/actions";
import type { Schemas } from "@openmetrics/api-client";
import type { CurrentUser, SiteOption } from "@/lib/data/types";
import { siteParser, withSite } from "@/lib/search-params";
import { t } from "@/lib/messages";
import { usePageTransition } from "@/components/layout/PageTransition";

/** `/websites/{id}/settings`, the settings page of one site. */
const SITE_SETTINGS_RE = /^\/websites\/([^/]+)\/settings$/;

/** Pages whose data depends on the selected date range. */
const RANGE_PAGES = ["/", "/events", "/reports", "/goals", "/funnels"];
/** Of those, the pages that compare with an earlier period; Funnels has none yet (issues.md). */
const COMPARE_PAGES = ["/", "/events", "/reports", "/goals"];
/** The pages that read the environment: those with a range, and Live. */
const ENVIRONMENT_PAGES = [...RANGE_PAGES, "/live"];

const pillClass =
  "h-9 gap-2 rounded-lg border border-border bg-card px-3 text-sm font-normal text-foreground hover:bg-muted";

/**
 * The organization switcher ({@link OrganizationSwitcher}; in the menu below `lg`), the site picker, the environment of a site with more than production ({@link EnvironmentPicker}), the comparison
 * ({@link ComparePicker}), the date range ({@link RangePicker}), the notification centre ({@link NotificationCentre}) and the
 * account menu. The selected site is the `site` URL
 * parameter; without one, or with one that names no site of the organization, the first site is shown, as the pages
 * do.
 */
export function TopBar({
  user,
  sites,
  organizations = [],
  organizationId,
  notifications,
}: {
  user: Pick<CurrentUser, "fullName" | "email" | "initial" | "picture">;
  sites: SiteOption[];
  /** The user's organizations, for the switcher. */
  organizations?: readonly Schemas["Organization"][];
  /** The organization shown. */
  organizationId?: string;
  /** The notification centre's first list; null when it could not be loaded, undefined to leave the centre out. */
  notifications?: Schemas["NotificationList"] | null;
}) {
  const pathname = usePathname();
  const [signingOut, startSignOut] = useTransition();
  const [site, setSite] = useQueryState("site", siteParser);
  const startTransition = usePageTransition();
  const router = useRouter();
  // On a website's settings page the picker shows that site, and choosing another opens its settings.
  const settingsOf = SITE_SETTINGS_RE.exec(pathname)?.[1];
  const choose = (id: string) =>
    settingsOf && settingsOf !== id ? router.push(withSite(`/websites/${id}/settings`, id)) : void setSite(id, { startTransition });
  const selected = sites.find((s) => s.id === (settingsOf ?? site)) ?? sites[0];

  return (
    <header className="flex flex-wrap items-center justify-between gap-x-2 gap-y-3 border-b border-border/70 px-4 py-4 sm:flex-nowrap sm:gap-4 sm:px-6 lg:px-10 compact:py-3">
      <div className="flex min-w-0 flex-1 items-center gap-2 sm:flex-initial">
        <MobileNav
          header={
            organizations.length > 0 && (
              <OrganizationSwitcher organizations={organizations} currentId={organizationId} />
            )
          }
        />
        {organizations.length > 0 && (
          <OrganizationSwitcher organizations={organizations} currentId={organizationId} className="hidden w-52 lg:flex" />
        )}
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

      {/* Below sm the pickers of the range take a row of their own, so the site picker keeps its room. */}
      <div className="contents sm:flex sm:shrink-0 sm:items-center sm:gap-4">
        {ENVIRONMENT_PAGES.includes(pathname) && (
          <div className="order-last flex w-full items-center gap-2 sm:order-none sm:w-auto">
            {selected && selected.environments.length > 1 && (
              <EnvironmentPicker key={selected.id} environments={selected.environments} className={pillClass} />
            )}
            {COMPARE_PAGES.includes(pathname) && <ComparePicker className={pillClass} />}
            {RANGE_PAGES.includes(pathname) && <RangePicker className={pillClass} />}
          </div>
        )}

        {notifications !== undefined && <NotificationCentre initial={notifications} organizationId={organizationId} />}

        <DropdownMenu>
          <DropdownMenuTrigger
            render={<Button variant="ghost" className="h-9 gap-2 rounded-full px-1 font-normal sm:pr-3" />}
          >
            <Avatar className="size-8" aria-hidden>
              {user.picture && <AvatarImage src={user.picture} alt="" referrerPolicy="no-referrer" />}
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
