"use server";

import { cookies } from "next/headers";
import { unstable_rethrow } from "next/navigation";
import { getDataSource } from "@/lib/data/source";
import { LOCALE_COOKIE, LOCALE_COOKIE_MAX_AGE } from "@/lib/i18n/cookie";
import { isLocale } from "@/lib/i18n/locales";
import type { MessageKey } from "@/lib/messages";

// The language switch of Settings → General (docs/ARCHITECTURE.md, C11).

export type LanguageResult = { ok: true } | { ok: false; error: MessageKey };

/**
 * Chooses the dashboard's language: stores it as the user's language (`PATCH /api/v1/me`), which other browsers and
 * emails follow, and in this browser's cookie, which wins over everything else here. The page then reloads.
 */
export async function setLanguage(locale: string): Promise<LanguageResult> {
  if (!isLocale(locale)) return { ok: false, error: "language.failed" };
  try {
    await (await getDataSource()).updateMe({ locale });
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, error: "language.failed" };
  }
  (await cookies()).set(LOCALE_COOKIE, locale, {
    maxAge: LOCALE_COOKIE_MAX_AGE,
    path: "/",
    sameSite: "lax",
    httpOnly: true,
    secure: process.env.NODE_ENV === "production",
  });
  return { ok: true };
}
