"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { DOCS_PAGES } from "@/components/docs/pages";
import { t } from "@/lib/messages";
import { cn } from "@/lib/utils";

export function DocsNav() {
  const pathname = usePathname();
  return (
    <nav aria-label={t("docs.nav")}>
      <ul className="flex flex-wrap gap-x-5 gap-y-2 text-sm">
        {DOCS_PAGES.map((page) => (
          <li key={page.href}>
            <Link
              href={page.href}
              aria-current={pathname === page.href ? "page" : undefined}
              className={cn(
                "rounded-sm text-muted-foreground hover:text-foreground focus-visible:ring-3 focus-visible:ring-ring/50 focus-visible:outline-none",
                "aria-[current=page]:font-medium aria-[current=page]:text-violet-700",
              )}
            >
              {t(page.title)}
            </Link>
          </li>
        ))}
      </ul>
    </nav>
  );
}
