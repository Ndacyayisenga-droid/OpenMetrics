"use client";

import { useRef, useState, useTransition, type FormEvent } from "react";
import { useQueryState } from "nuqs";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import {
  DOMAIN_RE,
  FieldError,
  MAX_NAME_LENGTH,
  normalise,
  selectClass,
  useOwnTimezone,
  useTimezoneOptions,
} from "@/components/websites/fields";
import { addWebsite, type AddWebsiteField } from "@/lib/data/site-actions";
import { siteParser } from "@/lib/search-params";
import { t, type MessageKey } from "@/lib/messages";
import { cn } from "@/lib/utils";

/**
 * The state of the add-website form: name, domain and timezone, created through the API. Repeated submits of the
 * same input send the same Idempotency-Key, so a double click or a retry after a network error creates one site.
 * The new site becomes the selected one (the `site` URL parameter), then `onAdded` runs.
 */
export function useAddWebsite(existing: readonly string[], onAdded?: () => void) {
  const [name, setName] = useState("");
  const [domain, setDomain] = useState("");
  // Rendered on the server too (onboarding): the user's own timezone and the full list come with hydration.
  const own = useOwnTimezone();
  const [chosen, setTimezone] = useState<string | null>(null);
  const timezone = chosen ?? own;
  const zones = useTimezoneOptions(timezone);
  const [errors, setErrors] = useState<Partial<Record<AddWebsiteField, MessageKey>>>({});
  const [formError, setFormError] = useState<MessageKey | null>(null);
  const [pending, startTransition] = useTransition();
  const [, setSite] = useQueryState("site", siteParser);
  const lastSubmit = useRef<{ input: string; key: string } | null>(null);

  function reset() {
    setName("");
    setDomain("");
    setTimezone(null);
    setErrors({});
    setFormError(null);
    lastSubmit.current = null;
  }

  function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending) return;
    const hostname = normalise(domain);
    const siteName = name.trim() || hostname;
    const found: Partial<Record<AddWebsiteField, MessageKey>> = {};
    if (!DOMAIN_RE.test(hostname)) found.hostname = "websitesPage.domainInvalid";
    else if (existing.includes(hostname)) found.hostname = "websitesPage.domainExists";
    if (siteName.length > MAX_NAME_LENGTH) found.name = "websitesPage.nameInvalid";
    setErrors(found);
    setFormError(null);
    if (Object.keys(found).length) return;

    const input = JSON.stringify([siteName, hostname, timezone]);
    if (lastSubmit.current?.input !== input) lastSubmit.current = { input, key: crypto.randomUUID() };
    const idempotencyKey = lastSubmit.current.key;
    startTransition(async () => {
      const result = await addWebsite({ name: siteName, hostname, timezone, idempotencyKey });
      if (!result.ok) {
        // The backend stored this answer with the key: a new attempt needs a new key (keepsIdempotencyKey).
        if (!result.keepKey) lastSubmit.current = null;
        setErrors(result.fieldErrors);
        setFormError(result.error ?? null);
        return;
      }
      reset();
      onAdded?.();
      // Not awaited: with `shallow: false` it resolves only once the page's data has reloaded, and until
      // then the transition would stay pending and the form could not be used again.
      void setSite(result.siteId);
    });
  }

  return { name, setName, domain, setDomain, zones, timezone, setTimezone, errors, formError, pending, onSubmit, reset };
}

export type AddWebsiteState = ReturnType<typeof useAddWebsite>;

/** The add-website fields in a form with the given id; its submit button may sit outside (`form={id}`). */
export function AddWebsiteFields({ id, form, autoFocus }: { id: string; form: AddWebsiteState; autoFocus?: boolean }) {
  const { errors, formError } = form;
  const described = (field: AddWebsiteField, hint?: string) =>
    [errors[field] ? `${field}-error` : undefined, hint].filter(Boolean).join(" ") || undefined;

  return (
    <form id={id} onSubmit={form.onSubmit} className="flex flex-col gap-4" noValidate>
      <div className="flex flex-col gap-2">
        <Label htmlFor="domain" className="font-normal">{t("websitesPage.domainLabel")}</Label>
        <Input
          id="domain"
          value={form.domain}
          onChange={(e) => form.setDomain(e.target.value)}
          placeholder={t("websitesPage.domainPlaceholder")}
          aria-invalid={errors.hostname ? true : undefined}
          aria-describedby={described("hostname")}
          autoComplete="off"
          autoFocus={autoFocus}
          className="h-9"
        />
        <FieldError id="hostname-error" error={errors.hostname} />
      </div>
      <div className="flex flex-col gap-2">
        <Label htmlFor="site-name" className="font-normal">{t("websitesPage.nameLabel")}</Label>
        <Input
          id="site-name"
          value={form.name}
          onChange={(e) => form.setName(e.target.value)}
          placeholder={normalise(form.domain) || t("websitesPage.namePlaceholder")}
          aria-invalid={errors.name ? true : undefined}
          aria-describedby={described("name", "site-name-hint")}
          maxLength={MAX_NAME_LENGTH}
          autoComplete="off"
          className="h-9"
        />
        <p id="site-name-hint" className="text-[13px] text-muted-foreground">{t("websitesPage.nameHint")}</p>
        <FieldError id="name-error" error={errors.name} />
      </div>
      <div className="flex flex-col gap-2">
        <Label htmlFor="timezone" className="font-normal">{t("websitesPage.timezoneLabel")}</Label>
        <select
          id="timezone"
          value={form.timezone}
          onChange={(e) => form.setTimezone(e.target.value)}
          aria-invalid={errors.timezone ? true : undefined}
          aria-describedby={described("timezone", "timezone-hint")}
          className={selectClass}
        >
          {form.zones.map((zone) => (
            <option key={zone} value={zone}>
              {zone}
            </option>
          ))}
        </select>
        <p id="timezone-hint" className="text-[13px] text-muted-foreground">{t("websitesPage.timezoneHint")}</p>
        <FieldError id="timezone-error" error={errors.timezone} />
      </div>
      <p role="alert" className={cn("text-[13px] text-destructive", !formError && "sr-only")}>
        {formError ? t(formError) : ""}
      </p>
    </form>
  );
}
