"use client";

import { createContext, type ReactNode } from "react";
import { setBrowserLocale } from "@/lib/i18n/browser-locale";
import type { Locale } from "@/lib/i18n/locales";

/** The page's language while client components render on the server. */
export const LocaleContext = createContext<Locale | null>(null);

/**
 * Gives client components the page's language: through context while they render on the server, and as the
 * browser's value once they run there. Rendered once, around the whole app, in the root layout.
 */
export function LocaleProvider({ locale, children }: { locale: Locale; children: ReactNode }) {
  if (typeof window !== "undefined") setBrowserLocale(locale);
  return <LocaleContext value={locale}>{children}</LocaleContext>;
}
