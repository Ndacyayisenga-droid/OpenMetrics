"use client";

import { useRef, useState, useTransition, type FormEvent } from "react";
import { useRouter } from "next/navigation";
import { Trash2 } from "lucide-react";
import { Panel } from "@/components/common/Panel";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogClose,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { FieldError } from "@/components/websites/fields";
import { deleteOrganization, renameOrganization } from "@/lib/data/organization-actions";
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
        <div className="flex flex-col gap-4">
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
          <DeleteOrganization organization={{ id: organization.id, name: saved }} />
        </div>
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

/**
 * Deletes the organization after the owner types its name; the app then shows another of the user's organizations.
 */
function DeleteOrganization({ organization }: { organization: { id: string; name: string } }) {
  const router = useRouter();
  const [open, setOpen] = useState(false);
  const [typed, setTyped] = useState("");
  const [error, setError] = useState<MessageKey | null>(null);
  const [pending, startTransition] = useTransition();
  // One key per dialog: a double click or a retry requests the deletion once.
  const idempotencyKey = useRef<string | null>(null);
  const confirmed = typed.trim() === organization.name;

  function confirm() {
    if (!confirmed || pending) return;
    idempotencyKey.current ??= crypto.randomUUID();
    const key = idempotencyKey.current;
    setError(null);
    startTransition(async () => {
      const result = await deleteOrganization(organization.id, key);
      if (result.ok) {
        setOpen(false);
        router.replace("/");
        router.refresh();
        return;
      }
      if (!result.keepKey) idempotencyKey.current = null;
      setError(result.error);
    });
  }

  return (
    <div className="flex flex-col items-start gap-3 border-t border-border pt-4 sm:flex-row sm:items-center sm:justify-between">
      <p className="text-[13px] text-muted-foreground">{t("settingsPage.deleteOrganizationText")}</p>
      <Button
        type="button"
        variant="outline"
        className="h-9 shrink-0 border-red-300 font-normal text-red-700 hover:bg-red-50 hover:text-red-800"
        onClick={() => setOpen(true)}
      >
        <Trash2 className="size-4" aria-hidden />
        {t("settingsPage.deleteOrganization")}
      </Button>
      <Dialog
        open={open}
        onOpenChange={(next) => {
          if (pending && !next) return;
          if (!next) {
            setError(null);
            setTyped("");
            idempotencyKey.current = null;
          }
          setOpen(next);
        }}
      >
        <DialogContent className="gap-5 p-6 sm:max-w-md">
          <DialogHeader>
            <DialogTitle className="text-base font-medium">
              {t("settingsPage.deleteOrganizationTitle", { organization: organization.name })}
            </DialogTitle>
            <DialogDescription>{t("settingsPage.deleteOrganizationDialogText")}</DialogDescription>
          </DialogHeader>
          <div className="flex flex-col gap-2">
            <Label htmlFor="delete-organization-name" className="font-normal">
              {t("settingsPage.deleteOrganizationType", { organization: organization.name })}
            </Label>
            <Input
              id="delete-organization-name"
              value={typed}
              onChange={(e) => setTyped(e.target.value)}
              onKeyDown={(e) => {
                if (e.key === "Enter") {
                  e.preventDefault();
                  confirm();
                }
              }}
              autoComplete="off"
              className="h-9"
            />
          </div>
          {error && (
            <p role="alert" className="text-[13px] text-destructive">
              {t(error)}
            </p>
          )}
          <DialogFooter className="-mx-6 -mb-6 px-6">
            <DialogClose disabled={pending} render={<Button type="button" variant="outline" className="h-9 font-normal" />}>
              {t("common.cancel")}
            </DialogClose>
            <Button
              type="button"
              onClick={confirm}
              disabled={pending || !confirmed}
              className="h-9 bg-red-700 font-normal text-white hover:bg-red-800"
            >
              {pending ? t("settingsPage.deletingOrganization") : t("settingsPage.deleteOrganizationConfirm")}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  );
}
