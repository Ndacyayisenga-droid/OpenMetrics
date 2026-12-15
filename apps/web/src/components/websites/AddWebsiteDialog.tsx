"use client";

import { useRef, useState, useTransition, type FormEvent, type ReactElement } from "react";
import { useQueryState } from "nuqs";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogClose,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
  DialogTrigger,
} from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { addWebsite, type AddWebsiteField } from "@/lib/data/site-actions";
import { siteParser } from "@/lib/search-params";
import { t, type MessageKey } from "@/lib/messages";
import { cn } from "@/lib/utils";

const DOMAIN_RE = /^(?!-)(?:[a-z0-9-]{1,63}\.)+[a-z]{2,}$/;

const MAX_NAME_LENGTH = 100;

/** A domain as typed or pasted, without scheme, path or a trailing dot. */
export function normalise(input: string): string {
  return input.trim().toLowerCase().replace(/^https?:\/\//, "").replace(/[/?#].*$/, "").replace(/\.$/, "");
}

/** The browser's IANA timezones, with the user's own first selected. */
function timezones(): { zones: string[]; own: string } {
  const own = Intl.DateTimeFormat().resolvedOptions().timeZone || "UTC";
  const zones = Intl.supportedValuesOf("timeZone");
  return { zones: zones.includes(own) ? zones : [own, ...zones], own };
}

const selectClass =
  "h-9 w-full min-w-0 rounded-lg border border-input bg-transparent px-2.5 text-base outline-none focus-visible:border-ring focus-visible:ring-3 focus-visible:ring-ring/50 aria-invalid:border-destructive aria-invalid:ring-3 aria-invalid:ring-destructive/20 md:text-sm";

function FieldError({ id, error }: { id: string; error: MessageKey | undefined }) {
  if (!error) return null;
  return (
    <p id={id} className="text-[13px] text-destructive">
      {t(error)}
    </p>
  );
}

/**
 * Adds a website: name, domain and timezone, created through the API. Repeated submits of the same input
 * send the same Idempotency-Key, so a double click or a retry after a network error creates one site.
 * The new site becomes the selected one.
 */
export function AddWebsiteDialog({ trigger, existing }: { trigger: ReactElement; existing: readonly string[] }) {
  const [open, setOpen] = useState(false);
  const [name, setName] = useState("");
  const [domain, setDomain] = useState("");
  const [{ zones, own }] = useState(timezones);
  const [timezone, setTimezone] = useState(own);
  const [errors, setErrors] = useState<Partial<Record<AddWebsiteField, MessageKey>>>({});
  const [formError, setFormError] = useState<MessageKey | null>(null);
  const [pending, startTransition] = useTransition();
  const [, setSite] = useQueryState("site", siteParser);
  const lastSubmit = useRef<{ input: string; key: string } | null>(null);

  function reset() {
    setName("");
    setDomain("");
    setTimezone(own);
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
        setErrors(result.fieldErrors);
        setFormError(result.error ?? null);
        return;
      }
      reset();
      setOpen(false);
      // Not awaited: with `shallow: false` it resolves only once the page's data has reloaded, and until
      // then the transition would stay pending and the dialog could not be opened again.
      void setSite(result.siteId);
    });
  }

  const described = (field: AddWebsiteField, hint?: string) =>
    [errors[field] ? `${field}-error` : undefined, hint].filter(Boolean).join(" ") || undefined;

  return (
    <Dialog
      open={open}
      onOpenChange={(next) => {
        // While saving, the dialog stays open so the result can be shown.
        if (pending && !next) return;
        setOpen(next);
        if (!next) reset();
      }}
    >
      <DialogTrigger render={trigger} />
      <DialogContent className="gap-5 p-6 sm:max-w-md">
        <DialogHeader>
          <DialogTitle className="text-base font-medium">{t("websitesPage.dialogTitle")}</DialogTitle>
          <DialogDescription>{t("websitesPage.dialogText")}</DialogDescription>
        </DialogHeader>
        <form id="add-website" onSubmit={onSubmit} className="flex flex-col gap-4" noValidate>
          <div className="flex flex-col gap-2">
            <Label htmlFor="domain" className="font-normal">{t("websitesPage.domainLabel")}</Label>
            <Input
              id="domain"
              value={domain}
              onChange={(e) => setDomain(e.target.value)}
              placeholder={t("websitesPage.domainPlaceholder")}
              aria-invalid={errors.hostname ? true : undefined}
              aria-describedby={described("hostname")}
              autoComplete="off"
              autoFocus
              className="h-9"
            />
            <FieldError id="hostname-error" error={errors.hostname} />
          </div>
          <div className="flex flex-col gap-2">
            <Label htmlFor="site-name" className="font-normal">{t("websitesPage.nameLabel")}</Label>
            <Input
              id="site-name"
              value={name}
              onChange={(e) => setName(e.target.value)}
              placeholder={normalise(domain) || t("websitesPage.namePlaceholder")}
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
              value={timezone}
              onChange={(e) => setTimezone(e.target.value)}
              aria-invalid={errors.timezone ? true : undefined}
              aria-describedby={described("timezone", "timezone-hint")}
              className={selectClass}
            >
              {zones.map((zone) => (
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
        <DialogFooter className="-mx-6 -mb-6 px-6">
          <DialogClose disabled={pending} render={<Button variant="outline" className="h-9 font-normal" />}>
            {t("common.cancel")}
          </DialogClose>
          <Button
            type="submit"
            form="add-website"
            disabled={pending}
            className="h-9 bg-violet-600 font-normal text-white hover:bg-violet-700"
          >
            {pending ? t("websitesPage.adding") : t("websitesPage.add")}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
