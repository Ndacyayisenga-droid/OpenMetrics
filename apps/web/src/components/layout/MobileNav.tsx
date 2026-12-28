"use client";

import { useEffect, useState, type ReactNode } from "react";
import { Menu, X } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Sheet, SheetClose, SheetContent, SheetTitle, SheetTrigger } from "@/components/ui/sheet";
import { SidebarContent } from "@/components/layout/Sidebar";
import { t } from "@/lib/messages";

/** Matches Tailwind's `lg` breakpoint, where the desktop sidebar appears. */
const DESKTOP_QUERY = "(min-width: 1024px)";

/**
 * Navigation for screens below the `lg` breakpoint: a menu button that opens
 * the sidebar content in a sheet, below the `header` (the organization switcher). Focus trapping, Escape and returning focus to
 * the button are handled by the Base UI dialog behind the sheet.
 */
export function MobileNav({ header }: { header?: ReactNode }) {
  const [open, setOpen] = useState(false);

  // Close the sheet if the window grows to the desktop layout while it is open.
  useEffect(() => {
    const query = window.matchMedia(DESKTOP_QUERY);
    const closeOnDesktop = (event: MediaQueryListEvent) => {
      if (event.matches) setOpen(false);
    };
    query.addEventListener("change", closeOnDesktop);
    return () => query.removeEventListener("change", closeOnDesktop);
  }, []);

  return (
    <Sheet open={open} onOpenChange={setOpen}>
      <SheetTrigger
        render={
          <Button variant="ghost" size="icon" className="size-9 shrink-0 lg:hidden" />
        }
        aria-label={t("nav.openMenu")}
      >
        <Menu className="size-5" strokeWidth={1.75} aria-hidden />
      </SheetTrigger>
      <SheetContent
        side="left"
        showCloseButton={false}
        className="w-64 max-w-[85vw] gap-0 overflow-y-auto border-sidebar-border bg-sidebar px-3.5 py-6 data-[side=left]:w-64"
      >
        <SheetTitle className="sr-only">{t("nav.menuTitle")}</SheetTitle>
        <SheetClose
          render={
            <Button
              variant="ghost"
              size="icon-sm"
              className="absolute top-6 right-3 text-sidebar-foreground hover:bg-sidebar-accent/50 hover:text-white"
            />
          }
          aria-label={t("nav.closeMenu")}
        >
          <X aria-hidden />
        </SheetClose>
        <SidebarContent onNavigate={() => setOpen(false)} header={header} />
      </SheetContent>
    </Sheet>
  );
}
