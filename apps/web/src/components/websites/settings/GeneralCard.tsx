"use client";

import { useState, useTransition, type FormEvent } from "react";
import { Panel } from "@/components/common/Panel";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { FieldError, MAX_NAME_LENGTH, selectClass, useTimezoneOptions } from "@/components/websites/fields";
import { updateWebsite, type SettingsField, type WebsiteUpdate } from "@/lib/data/site-settings-actions";
import { t, type MessageKey } from "@/lib/messages";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";
import { cn } from "@/lib/utils";

/** The website's name and timezone. Only changed values are sent. */
export function GeneralCard({ siteId, name: savedName, timezone: savedTimezone }: { siteId: string; name: string; timezone: string }) {
  const [name, setName] = useState(savedName);
  const [timezone, setTimezone] = useState(savedTimezone);
  const zones = useTimezoneOptions(savedTimezone);
  const [errors, setErrors] = useState<Partial<Record<SettingsField, MessageKey>>>({});
  const [formError, setFormError] = useState<MessageKey | null>(null);
  const [saved, setSaved] = useState(false);
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();

  const update: WebsiteUpdate = {};
  if (name.trim() !== savedName) update.name = name.trim();
  if (timezone !== savedTimezone) update.timezone = timezone;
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
