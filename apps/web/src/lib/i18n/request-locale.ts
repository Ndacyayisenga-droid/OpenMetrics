import "server-only";
import { lang } from "next/root-params";
import { DEFAULT_LOCALE, isLocale, type Locale } from "@/lib/i18n/locales";
import { setRequestLocale } from "@/lib/messages";

/**
 * Sets this render's language for `t` and the formatters, and returns it. Every page, layout, loading and not-found
 * file and every `generateMetadata` awaits it first: Next.js renders layouts and pages side by side, so none can
 * rely on another having done it. Components they render read the language it set.
 *
 * The language is the root segment `[lang]`, which the proxy adds to every page's path (src/lib/i18n/proxy-locale.ts)
 * without changing the address in the browser; each page is prerendered in each language.
 */
export async function initLocale(): Promise<Locale> {
  const value = await lang();
  const locale = isLocale(value) ? value : DEFAULT_LOCALE;
  setRequestLocale(locale);
  return locale;
}
