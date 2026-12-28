import { DEFAULT_LOCALE, type Locale } from "@/lib/i18n/locales";

/**
 * The language of the page in the browser, set by `LocaleProvider` when the app renders. A browser shows one user's
 * pages, so one value is right there; on the server, where requests of different users run side by side, it is never
 * read (see `currentLocale` in messages.ts).
 */
export const browserLocale: { current: Locale } = { current: DEFAULT_LOCALE };

/**
 * Sets the browser's language. `LocaleProvider` calls it while rendering, before its children render: an effect
 * would run after them, too late for their first render.
 */
export function setBrowserLocale(locale: Locale): void {
  browserLocale.current = locale;
}
