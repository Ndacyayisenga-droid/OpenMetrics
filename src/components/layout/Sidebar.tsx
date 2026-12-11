"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import {
  BookOpen,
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
import { plan } from "@/lib/dashboard-data";
import { t, type MessageKey } from "@/lib/messages";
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
  { href: "/community", labelKey: "nav.community", icon: Users },
];

function isActive(pathname: string, href: string): boolean {
  return href === "/" ? pathname === "/" : pathname.startsWith(href);
}

function NavLink({ item, active }: { item: NavItem; active: boolean }) {
  const Icon = item.icon;
  return (
    <Link
      href={item.href}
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

export function Sidebar() {
  const pathname = usePathname();

  return (
    <aside className="sticky top-0 hidden h-screen w-56 shrink-0 flex-col bg-sidebar px-3.5 py-6 lg:flex">
      <Link href="/" className="mb-8 flex items-center gap-2.5 px-3">
        <Logo className="size-7" />
        <span className="text-lg font-medium tracking-tight text-white">{t("app.name")}</span>
      </Link>

      <nav className="flex flex-col gap-0.5" aria-label="Primary">
        {primaryNav.map((item) => (
          <NavLink key={item.href} item={item} active={isActive(pathname, item.href)} />
        ))}
      </nav>

      <div className="mt-auto flex flex-col gap-5">
        <nav className="flex flex-col gap-0.5" aria-label="Resources">
          {secondaryNav.map((item) => (
            <NavLink key={item.href} item={item} active={isActive(pathname, item.href)} />
          ))}
        </nav>

        <div className="rounded-xl bg-white/5 p-3.5 ring-1 ring-white/5">
          <p className="text-sm font-medium text-white">{t("plan.name")}</p>
          <p className="mb-3 text-[13px] text-sidebar-foreground/80">
            {t("plan.daysLeft", { days: plan.daysLeft })}
          </p>
          <Button className="h-9 w-full bg-linear-to-r from-violet-500 to-indigo-400 font-normal hover:from-violet-400 hover:to-indigo-300">
            {t("plan.upgrade")}
          </Button>
        </div>
      </div>
    </aside>
  );
}
