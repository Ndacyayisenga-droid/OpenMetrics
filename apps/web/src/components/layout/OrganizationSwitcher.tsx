"use client";

import type { Schemas } from "@openmetrics/api-client";
import { Building2, ChevronDown, Plus } from "lucide-react";
import { useRouter } from "next/navigation";
import { useId, useState, useTransition, type FormEvent } from "react";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuGroup,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuRadioGroup,
  DropdownMenuRadioItem,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { createOrganization, selectOrganization } from "@/lib/data/organization-actions";
import { t, type MessageKey } from "@/lib/messages";
import { roleLabel } from "@/lib/roles";
import { cn } from "@/lib/utils";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";

/**
 * Chooses which of the user's organizations the app shows, and creates another one. The choice is kept in a cookie
 * (src/lib/organization-cookie.ts); after a switch the app opens the dashboard, because the selected site, filters and
 * other URL state belong to the previous organization.
 */
export function OrganizationSwitcher({
  organizations,
  currentId,
  className,
}: {
  organizations: readonly Schemas["Organization"][];
  /** The organization shown now. */
  currentId: string | undefined;
  className?: string;
}) {
  const router = useRouter();
  const [creating, setCreating] = useState(false);
  const [error, setError] = useState<MessageKey | null>(null);
  const [pending, startTransition] = useTransition();
  const current = organizations.find((organization) => organization.id === currentId) ?? organizations[0];

  function choose(id: string) {
    if (id === current?.id) return;
    setError(null);
    startTransition(async () => {
      const result = await selectOrganization(id);
      if (!result.ok) {
        setError(result.error);
        return;
      }
      router.push("/");
      router.refresh();
    });
  }

  return (
    <div className={cn("flex min-w-0 flex-col", className)}>
      <DropdownMenu>
        <DropdownMenuTrigger
          disabled={pending}
          render={
            <Button
              variant="outline"
              className="h-9 min-w-0 justify-between gap-2 rounded-lg border border-border bg-card px-3 text-sm font-normal text-foreground hover:bg-muted"
            />
          }
        >
          <span className="flex min-w-0 items-center gap-2.5">
            <Building2 className="size-4 shrink-0 text-muted-foreground" aria-hidden />
            {/* The accessible name keeps the visible organization name (WCAG 2.5.3, label in name). */}
            <span className="sr-only">{t("organizations.select")}: </span>
            <span className="truncate">{current?.name ?? t("organizations.none")}</span>
          </span>
          <ChevronDown className="size-3.5 shrink-0 text-muted-foreground" aria-hidden />
        </DropdownMenuTrigger>
        <DropdownMenuContent className="w-64">
          <DropdownMenuGroup>
            <DropdownMenuLabel>{t("organizations.title")}</DropdownMenuLabel>
            <DropdownMenuRadioGroup value={current?.id ?? ""} onValueChange={(value: string) => choose(value)}>
              {organizations.map((organization) => (
                <DropdownMenuRadioItem key={organization.id} value={organization.id} closeOnClick>
                  <span className="flex min-w-0 flex-1 items-center justify-between gap-3">
                    <span className="truncate">{organization.name}</span>
                    <span className="shrink-0 text-xs text-muted-foreground">{roleLabel(organization.role)}</span>
                  </span>
                </DropdownMenuRadioItem>
              ))}
            </DropdownMenuRadioGroup>
          </DropdownMenuGroup>
          <DropdownMenuSeparator />
          <DropdownMenuItem onClick={() => setCreating(true)}>
            <Plus aria-hidden />
            {t("organizations.create")}
          </DropdownMenuItem>
        </DropdownMenuContent>
      </DropdownMenu>
      {error && (
        <p role="alert" className="mt-1 text-xs text-destructive">
          {t(error)}
        </p>
      )}
      <CreateOrganizationDialog open={creating} onOpenChange={setCreating} />
    </div>
  );
}

function CreateOrganizationDialog({ open, onOpenChange }: { open: boolean; onOpenChange: (open: boolean) => void }) {
  const id = useId();
  const router = useRouter();
  const [name, setName] = useState("");
  const [error, setError] = useState<{ message: MessageKey; nameField: boolean } | null>(null);
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();

  function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending) return;
    const key = idempotency.keyFor(name.trim());
    setError(null);
    startTransition(async () => {
      const result = await createOrganization(name, key);
      if (result.ok) {
        idempotency.reset();
        setName("");
        onOpenChange(false);
        router.push("/");
        router.refresh();
        return;
      }
      if (!result.keepKey) idempotency.reset();
      setError({ message: result.error, nameField: result.nameField === true });
    });
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="sm:max-w-md">
        <form onSubmit={onSubmit} className="flex flex-col gap-4" noValidate>
          <DialogHeader>
            <DialogTitle>{t("organizations.createTitle")}</DialogTitle>
            <DialogDescription>{t("organizations.createText")}</DialogDescription>
          </DialogHeader>
          <div className="flex flex-col gap-1.5">
            <Label htmlFor={`${id}-name`} className="font-normal">
              {t("organizations.name")}
            </Label>
            <Input
              id={`${id}-name`}
              value={name}
              maxLength={100}
              onChange={(e) => setName(e.target.value)}
              aria-invalid={error?.nameField || undefined}
              aria-describedby={error ? `${id}-error` : undefined}
            />
          </div>
          {error && (
            <p id={`${id}-error`} role="alert" className="text-sm text-destructive">
              {t(error.message)}
            </p>
          )}
          <DialogFooter>
            <Button type="button" variant="outline" className="font-normal" onClick={() => onOpenChange(false)}>
              {t("organizations.cancel")}
            </Button>
            {/* violet-600: white text on the primary colour (#8b5cf6) misses the 4.5:1 contrast for small text. */}
            <Button type="submit" disabled={pending} className="bg-violet-600 font-normal text-white hover:bg-violet-700">
              {pending ? t("organizations.creating") : t("organizations.createButton")}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
