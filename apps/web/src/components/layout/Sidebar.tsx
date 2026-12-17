"use client";

import { Suspense } from "react";
import { SampleDataBadge } from "@/components/common/SampleData";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { useQueryState } from "nuqs";
import {
  BookOpen,
  BookText,
  ChartColumnBig,
  CodeXml,
  CreditCard,
  FileText,
  Globe,
  ScanSearch,
  House,
  Settings,
  Target,
  Users,
  type LucideIcon,
} from "lucide-react";
import { Button } from "@/components/ui/button";
import { Logo } from "@/components/layout/Logo";
import { trialPlan } from "@/lib/data/mock-only";
import { t, type MessageKey } from "@/lib/messages";
import { siteParser, withSite } from "@/lib/search-params";
import { cn } from "@/lib/utils";

interface NavItem {
  href: string;
  labelKey: MessageKey;
  icon: LucideIcon;
}

const primaryNav: NavItem[] = [
  { href: "/", labelKey: "nav.dashboard", icon: House },
  { href: "/websites", labelKey: "nav.websites", icon: Globe },
  { href: "/events", labelKey: "nav.events", icon: ChartColumnBig },
  { href: "/explorer", labelKey: "nav.explorer", icon: ScanSearch },
  { href: "/goals", labelKey: "nav.goals", icon: Target },
  { href: "/reports", labelKey: "nav.reports", icon: FileText },
  { href: "/developers", labelKey: "nav.developers", icon: CodeXml },
  { href: "/billing", labelKey: "nav.billing", icon: CreditCard },
  { href: "/settings", labelKey: "nav.settings", icon: Settings },
];

const secondaryNav: NavItem[] = [
  { href: "/docs", labelKey: "nav.documentation", icon: BookOpen },
  { href: "/glossary", labelKey: "nav.glossary", icon: BookText },
  { href: "/community", labelKey: "nav.community", icon: Users },
];

function isActive(pathname: string, href: string): boolean {
  return href === "/" ? pathname === "/" : pathname.startsWith(href);
}

function NavLink({
  item,
  active,
  site,
  onNavigate,
}: {
  item: NavItem;
  active: boolean;
  /** The selected site, kept in the link so every page shows the same site. */
  site: string | null;
  onNavigate?: () => void;
}) {
  const Icon = item.icon;
  return (
    <Link
      href={withSite(item.href, site)}
      onClick={onNavigate}
      aria-current={active ? "page" : undefined}
      className={cn(
        "flex items-center gap-3 rounded-lg px-3.5 py-2 text-sm transition-colors",
        active
          ? "bg-sidebar-accent font-medium text-sidebar-accent-foreground"
          : "text-sidebar-foreground/85 hover:bg-sidebar-accent/50 hover:text-sidebar-accent-foreground",
      )}
    >
      <Icon className="size-4.5 shrink-0" strokeWidth={1.75} aria-hidden />
      {t(item.labelKey)}
    </Link>
  );
}

function NavLinks({
  items,
  site,
  pathname,
  onNavigate,
}: {
  items: NavItem[];
  site: string | null;
  pathname: string | null;
  onNavigate?: () => void;
}) {
  return items.map((item) => (
    <NavLink
      key={item.href}
      item={item}
      active={pathname !== null && isActive(pathname, item.href)}
      site={site}
      onNavigate={onNavigate}
    />
  ));
}

/**
 * The links with the selected site and the current page from the URL. Reads URL data, which routes with
 * dynamic segments (`/websites/[id]/settings`) only have per request, so it renders inside <Suspense>.
 */
function SiteNavLinks(props: { items: NavItem[]; onNavigate?: () => void }) {
  const [site] = useQueryState("site", siteParser);
  const pathname = usePathname();
  return <NavLinks {...props} site={site} pathname={pathname} />;
}

/** The links, keeping the selected site and marking the current page; until the URL is read (prerendering), plain. */
function Links({ items, onNavigate }: { items: NavItem[]; onNavigate?: () => void }) {
  return (
    <Suspense fallback={<NavLinks items={items} site={null} pathname={null} onNavigate={onNavigate} />}>
      <SiteNavLinks items={items} onNavigate={onNavigate} />
    </Suspense>
  );
}

/**
 * Logo, navigation and plan card. Shared by the desktop sidebar and the
 * mobile navigation sheet, so both always show the same links.
 */
export function SidebarContent({ onNavigate }: { onNavigate?: () => void }) {
  return (
    <>
      <Link href="/" onClick={onNavigate} className="mb-8 flex items-center gap-2.5 px-3">
        <Logo className="size-7" />
        <span className="text-lg font-medium tracking-tight text-white">{t("app.name")}</span>
      </Link>

      <nav className="flex flex-col gap-0.5" aria-label={t("nav.primary")}>
        <Links items={primaryNav} onNavigate={onNavigate} />
      </nav>

      <div className="mt-auto flex flex-col gap-5 pt-6">
        <nav className="flex flex-col gap-0.5" aria-label={t("nav.resources")}>
          <Links items={secondaryNav} onNavigate={onNavigate} />
        </nav>

        <div className="rounded-xl bg-white/5 p-3.5 ring-1 ring-white/5">
          {/* TODO(P5, plans and subscriptions): a real plan, or hide the card until there is one. */}
          <div className="flex items-center justify-between gap-2">
            <p className="text-sm font-medium text-white">{t("plan.name")}</p>
            <SampleDataBadge className="border-amber-300/40 bg-amber-300/10 text-amber-200" />
          </div>
          <p className="mb-3 text-[13px] text-sidebar-foreground/80">
            {t("plan.daysLeft", { days: trialPlan.daysLeft })}
          </p>
          <Button className="h-9 w-full bg-linear-to-r from-violet-500 to-indigo-400 font-normal hover:from-violet-400 hover:to-indigo-300">
            {t("plan.upgrade")}
          </Button>
        </div>
      </div>
    </>
  );
}

/** Desktop sidebar, visible from the `lg` breakpoint. Below it, see MobileNav. */
export function Sidebar() {
  return (
    <aside className="sticky top-0 hidden h-screen w-56 shrink-0 flex-col bg-sidebar px-3.5 py-6 lg:flex">
      <SidebarContent />
    </aside>
  );
}
