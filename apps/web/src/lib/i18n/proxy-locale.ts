import { LOCALE_COOKIE } from "@/lib/i18n/cookie";
import { negotiateLocale, toLocale, type Locale } from "@/lib/i18n/locales";

/**
 * The language of a page request (docs/ARCHITECTURE.md, C11): the one in the cookie, which holds the user's language
 * (chosen in Settings → General, or copied from the account at the first signed-in request), else the browser's
 * (`Accept-Language`).
 */
export function requestLocale(cookieValue: string | undefined, acceptLanguage: string | null): Locale {
  return toLocale(cookieValue) ?? negotiateLocale(acceptLanguage);
}

/** The internal path of a page in a language: the root segment `[lang]` in front, which the browser never sees. */
export function localizedPath(locale: Locale, pathname: string): string {
  return `/${locale}${pathname === "/" ? "" : pathname}`;
}

export { LOCALE_COOKIE };
