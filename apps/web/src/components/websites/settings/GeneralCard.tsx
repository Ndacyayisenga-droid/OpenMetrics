"use client";

import { useState, useTransition, type FormEvent } from "react";
import { Panel } from "@/components/common/Panel";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import {
  currencyLabel,
  FieldError,
  MAX_NAME_LENGTH,
  REPORTING_CURRENCIES,
  selectClass,
  useTimezoneOptions,
  type PersonalDataGuard,
  type ReportingCurrency,
} from "@/components/websites/fields";
import { updateWebsite, type SettingsField, type WebsiteUpdate } from "@/lib/data/site-settings-actions";
import { t, type MessageKey } from "@/lib/messages";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";
import { cn } from "@/lib/utils";

/** The website's name, timezone, reporting currency and personal-data guard. Only changed values are sent. */
export function GeneralCard({
  siteId,
  name: savedName,
  timezone: savedTimezone,
  reportingCurrency: savedCurrency,
  personalDataGuard: savedGuard,
}: {
  siteId: string;
  name: string;
  timezone: string;
  reportingCurrency: ReportingCurrency;
  personalDataGuard: PersonalDataGuard;
}) {
  const [name, setName] = useState(savedName);
  const [timezone, setTimezone] = useState(savedTimezone);
  const [currency, setCurrency] = useState<ReportingCurrency>(savedCurrency);
  const [guard, setGuard] = useState<PersonalDataGuard>(savedGuard);
  const zones = useTimezoneOptions(savedTimezone);
  const [errors, setErrors] = useState<Partial<Record<SettingsField, MessageKey>>>({});
  const [formError, setFormError] = useState<MessageKey | null>(null);
  const [saved, setSaved] = useState(false);
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();

  const update: WebsiteUpdate = {};
  if (name.trim() !== savedName) update.name = name.trim();
  if (timezone !== savedTimezone) update.timezone = timezone;
  if (currency !== savedCurrency) update.reporting_currency = currency;
  if (guard !== savedGuard) update.personal_data_guard = guard;
  const changed = Object.keys(update).length > 0;

  function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending || !changed) return;
    setSaved(false);
    setFormError(null);
    if (update.name !== undefined && (update.name.length === 0 || update.name.length > MAX_NAME_LENGTH)) {
      setErrors({ name: "websitesPage.nameInvalid" });
      return;
    }
    setErrors({});
    const key = idempotency.keyFor({ siteId, update });
    startTransition(async () => {
      const result = await updateWebsite(siteId, update, key);
      if (result.ok) {
        idempotency.reset();
        setSaved(true);
        return;
      }
      if (!result.keepKey) idempotency.reset();
      setErrors(result.fieldErrors);
      setFormError(result.error ?? null);
    });
  }

  const described = (field: SettingsField, ...hints: (string | false)[]) =>
    [errors[field] && `general-${field}-error`, ...hints].filter(Boolean).join(" ") || undefined;

  return (
    <Panel title={t("siteSettings.general")}>
      <form onSubmit={onSubmit} className="flex flex-col gap-4" noValidate>
        <div className="flex flex-col gap-2">
          <Label htmlFor="general-name" className="font-normal">{t("websitesPage.nameLabel")}</Label>
          <Input
            id="general-name"
            value={name}
            onChange={(e) => {
              setName(e.target.value);
              setSaved(false);
            }}
            aria-invalid={errors.name ? true : undefined}
            aria-describedby={described("name")}
            maxLength={MAX_NAME_LENGTH}
            autoComplete="off"
            className="h-9"
          />
          <FieldError id="general-name-error" error={errors.name} />
        </div>
        <div className="flex flex-col gap-2">
          <Label htmlFor="general-timezone" className="font-normal">{t("websitesPage.timezoneLabel")}</Label>
          <select
            id="general-timezone"
            value={timezone}
            onChange={(e) => {
              setTimezone(e.target.value);
              setSaved(false);
            }}
            aria-invalid={errors.timezone ? true : undefined}
            aria-describedby={described("timezone", "general-timezone-hint", timezone !== savedTimezone && "general-timezone-warning")}
            className={selectClass}
          >
            {zones.map((zone) => (
              <option key={zone} value={zone}>
                {zone}
              </option>
            ))}
          </select>
          <p id="general-timezone-hint" className="text-[13px] text-muted-foreground">{t("websitesPage.timezoneHint")}</p>
          {timezone !== savedTimezone && (
            <p id="general-timezone-warning" className="rounded-lg bg-amber-50 px-3 py-2 text-[13px] text-amber-950 ring-1 ring-amber-200">
              {t("siteSettings.timezoneWarning")}
            </p>
          )}
          <FieldError id="general-timezone-error" error={errors.timezone} />
        </div>
        <div className="flex flex-col gap-2">
          <Label htmlFor="general-currency" className="font-normal">{t("siteSettings.reportingCurrency")}</Label>
          <select
            id="general-currency"
            value={currency}
            onChange={(e) => {
              setCurrency(e.target.value as ReportingCurrency);
              setSaved(false);
            }}
            aria-invalid={errors.reportingCurrency ? true : undefined}
            aria-describedby={described("reportingCurrency", "general-currency-hint")}
            className={selectClass}
          >
            {REPORTING_CURRENCIES.map((code) => (
              <option key={code} value={code}>
                {currencyLabel(code)}
              </option>
            ))}
          </select>
          <p id="general-currency-hint" className="text-[13px] text-muted-foreground">{t("siteSettings.reportingCurrencyHint")}</p>
          <FieldError id="general-reportingCurrency-error" error={errors.reportingCurrency} />
        </div>
        <div className="flex flex-col gap-2">
          <Label htmlFor="general-guard" className="font-normal">{t("siteSettings.personalDataGuard")}</Label>
          <select
            id="general-guard"
            value={guard}
            onChange={(e) => {
              setGuard(e.target.value as PersonalDataGuard);
              setSaved(false);
            }}
            aria-invalid={errors.personalDataGuard ? true : undefined}
            aria-describedby={described("personalDataGuard", "general-guard-hint")}
            className={selectClass}
          >
            <option value="warn">{t("siteSettings.personalDataGuardWarn")}</option>
            <option value="block">{t("siteSettings.personalDataGuardBlock")}</option>
          </select>
          <p id="general-guard-hint" className="text-[13px] text-muted-foreground">{t("siteSettings.personalDataGuardHint")}</p>
          <FieldError id="general-personalDataGuard-error" error={errors.personalDataGuard} />
        </div>
        <div className="flex flex-wrap items-center gap-3">
          <Button type="submit" disabled={pending || !changed} className="h-9 bg-violet-600 font-normal text-white hover:bg-violet-700">
            {pending ? t("siteSettings.saving") : t("siteSettings.save")}
          </Button>
          <p role="status" className="text-[13px] text-emerald-700">
            {saved ? t("siteSettings.saved") : ""}
          </p>
        </div>
        <p role="alert" className={cn("text-[13px] text-destructive", !formError && "sr-only")}>
          {formError ? t(formError) : ""}
        </p>
      </form>
    </Panel>
  );
}
