"use client";

import { createContext, startTransition as plainTransition, useContext, useTransition, type ReactNode, type TransitionStartFunction } from "react";
import { cn } from "@/lib/utils";

const PageTransitionContext = createContext<{ pending: boolean; start: TransitionStartFunction } | null>(null);

/**
 * One transition for changes that reload the page's server data in place: another site, another range. Run through it,
 * React keeps the current page on screen until the new one is ready, instead of showing the loading skeleton again,
 * and `PageMain` marks the page as updating meanwhile.
 */
export function PageTransitionProvider({ children }: { children: ReactNode }) {
  const [pending, start] = useTransition();
  return <PageTransitionContext value={{ pending, start }}>{children}</PageTransitionContext>;
}

/** The transition to pass to nuqs (`startTransition` option) for updates that reload the page's data. */
export function usePageTransition(): TransitionStartFunction {
  return useContext(PageTransitionContext)?.start ?? plainTransition;
}

/**
 * The page area. While a page update is pending it keeps the current content, dimmed after a short delay (so quick
 * updates do not flicker) and marked busy for screen readers.
 */
export function PageMain({ className, children }: { className?: string; children: ReactNode }) {
  const pending = useContext(PageTransitionContext)?.pending ?? false;
  return (
    <main
      // The target of the skip link (app/(app)/layout.tsx); focusable from it, not by Tab.
      id="main"
      tabIndex={-1}
      aria-busy={pending}
      data-pending={pending || undefined}
      className={cn("outline-none transition-opacity duration-200 data-pending:opacity-60 data-pending:delay-150", className)}
    >
      {children}
    </main>
  );
}
