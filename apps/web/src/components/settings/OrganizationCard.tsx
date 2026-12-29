"use client";

import { useState, useTransition, type FormEvent } from "react";
import { Panel } from "@/components/common/Panel";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { FieldError } from "@/components/websites/fields";
import { renameOrganization } from "@/lib/data/organization-actions";
import { t, type MessageKey } from "@/lib/messages";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";
import { cn } from "@/lib/utils";

/** The most characters of an organization's name (contract, `OrganizationUpdate.name`). */
const MAX_NAME_LENGTH = 100;

/** The current organization's name: owners rename it, everyone else reads it. */
export function OrganizationCard({
  organization,
}: {
  organization: { id: string; name: string; canRename: boolean };
}) {
  const [name, setName] = useState(organization.name);
  const [saved, setSaved] = useState(organization.name);
  const [error, setError] = useState<MessageKey | null>(null);
  const [formError, setFormError] = useState<MessageKey | null>(null);
  const [done, setDone] = useState(false);
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();
  const changed = name.trim() !== saved;

  function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending || !changed) return;
    const trimmed = name.trim();
    setDone(false);
    setFormError(null);
    if (trimmed.length === 0 || trimmed.length > MAX_NAME_LENGTH) {
      setError("organizations.nameInvalid");
      return;
    }
    setError(null);
    const key = idempotency.keyFor({ organizationId: organization.id, name: trimmed });
    startTransition(async () => {
      const result = await renameOrganization(organization.id, trimmed, key);
      if (result.ok) {
        idempotency.reset();
        setSaved(result.value.name);
        setName(result.value.name);
        setDone(true);
        return;
      }
      if (!result.keepKey) idempotency.reset();
      if (result.nameField) setError(result.error);
      else setFormError(result.error);
    });
  }

  return (
    <Panel title={t("settingsPage.organization")}>
      {organization.canRename ? (
        <form onSubmit={onSubmit} className="flex flex-col gap-4" noValidate>
          <div className="flex flex-col gap-2">
            <Label htmlFor="organization-name" className="font-normal">
              {t("settingsPage.organizationName")}
            </Label>
            <Input
              id="organization-name"
              value={name}
              onChange={(e) => {
                setName(e.target.value);
                setDone(false);
              }}
              aria-invalid={error ? true : undefined}
              aria-describedby={error ? "organization-name-error" : undefined}
              maxLength={MAX_NAME_LENGTH}
              autoComplete="organization"
              className="h-9"
            />
            <FieldError id="organization-name-error" error={error ?? undefined} />
          </div>
          <div className="flex flex-wrap items-center gap-3">
            <Button type="submit" disabled={pending || !changed} className="h-9 bg-violet-600 font-normal text-white hover:bg-violet-700">
              {pending ? t("siteSettings.saving") : t("siteSettings.save")}
            </Button>
            <p role="status" className="text-[13px] text-emerald-700">
              {done ? t("siteSettings.saved") : ""}
            </p>
          </div>
          <p role="alert" className={cn("text-[13px] text-destructive", !formError && "sr-only")}>
            {formError ? t(formError) : ""}
          </p>
        </form>
      ) : (
        <dl className="flex flex-col gap-1 text-sm">
          <dt className="text-[13px] text-muted-foreground">{t("settingsPage.organizationName")}</dt>
          <dd>{organization.name}</dd>
          <dd className="mt-2 text-[13px] text-muted-foreground">{t("settingsPage.organizationOwnersOnly")}</dd>
        </dl>
      )}
    </Panel>
  );
}
