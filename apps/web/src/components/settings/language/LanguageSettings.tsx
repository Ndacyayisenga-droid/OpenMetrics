"use client";

import { useState, useTransition, type FormEvent } from "react";
import { Panel } from "@/components/common/Panel";
import { primaryButton } from "@/components/settings/data/shared";
import { Button } from "@/components/ui/button";
import { setLanguage } from "@/lib/data/language-actions";
import { LOCALE_NAMES, LOCALES, type Locale } from "@/lib/i18n/locales";
import { currentLocale, t, type MessageKey } from "@/lib/messages";
import { selectClass } from "@/components/websites/fields";

/** Reloads the page; a function so tests can replace it. */
export const reload = { page: () => window.location.reload() };

/**
 * The dashboard's language (Settings → General). Saving stores it for the user and this browser, then reloads the
 * page, so every part of it, the server's included, uses the new language.
 */
export function LanguageSettings() {
  const current = currentLocale();
  const [locale, setLocale] = useState<Locale>(current);
  const [error, setError] = useState<MessageKey | null>(null);
  const [pending, startTransition] = useTransition();

  function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError(null);
    startTransition(async () => {
      const result = await setLanguage(locale);
      if (result.ok) reload.page();
      else setError(result.error);
    });
  }

  return (
    <Panel title={t("language.title")}>
      <form onSubmit={onSubmit} className="flex flex-col gap-3 text-[13px]">
        <p className="text-muted-foreground">{t("language.text")}</p>
        <div className="flex flex-wrap items-end gap-3">
          <label className="flex flex-col gap-1.5">
            <span className="font-medium">{t("language.label")}</span>
            <select
              className={selectClass}
              value={locale}
              onChange={(event) => setLocale(event.target.value as Locale)}
              disabled={pending}
            >
              {LOCALES.map((option) => (
                <option key={option} value={option} lang={option}>
                  {LOCALE_NAMES[option]}
                </option>
              ))}
            </select>
          </label>
          <Button type="submit" disabled={pending || locale === current} className={primaryButton}>
            {t("language.save")}
          </Button>
        </div>
        {error && (
          <p role="alert" className="text-destructive">
            {t(error)}
          </p>
        )}
      </form>
    </Panel>
  );
}
