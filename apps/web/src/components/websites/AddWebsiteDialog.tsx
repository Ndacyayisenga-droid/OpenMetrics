"use client";

import { useState, type FormEvent, type ReactElement } from "react";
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
import { useSites } from "@/components/common/SitesProvider";
import { t } from "@/lib/messages";

const DOMAIN_RE = /^(?!-)(?:[a-z0-9-]{1,63}\.)+[a-z]{2,}$/;

function normalise(input: string): string {
  return input.trim().toLowerCase().replace(/^https?:\/\//, "").replace(/\/.*$/, "");
}

export function AddWebsiteDialog({ trigger }: { trigger: ReactElement }) {
  const { sites, add } = useSites();
  const [open, setOpen] = useState(false);
  const [value, setValue] = useState("");
  const [error, setError] = useState<string | null>(null);

  function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const domain = normalise(value);
    if (!DOMAIN_RE.test(domain)) return setError(t("websitesPage.domainInvalid"));
    if (sites.some((s) => s.domain === domain)) return setError(t("websitesPage.domainExists"));
    add(domain);
    setValue("");
    setError(null);
    setOpen(false);
  }

  return (
    <Dialog
      open={open}
      onOpenChange={(next) => {
        setOpen(next);
        if (!next) setError(null);
      }}
    >
      <DialogTrigger render={trigger} />
      <DialogContent className="gap-5 p-6 sm:max-w-md">
        <DialogHeader>
          <DialogTitle className="text-base font-medium">{t("websitesPage.dialogTitle")}</DialogTitle>
          <DialogDescription>{t("websitesPage.dialogText")}</DialogDescription>
        </DialogHeader>
        <form id="add-website" onSubmit={onSubmit} className="flex flex-col gap-2" noValidate>
          <Label htmlFor="domain" className="font-normal">{t("websitesPage.domainLabel")}</Label>
          <Input
            id="domain"
            value={value}
            onChange={(e) => setValue(e.target.value)}
            placeholder={t("websitesPage.domainPlaceholder")}
            aria-invalid={error ? true : undefined}
            aria-describedby={error ? "domain-error" : undefined}
            autoFocus
            className="h-9"
          />
          {error && (
            <p id="domain-error" className="text-[13px] text-destructive">
              {error}
            </p>
          )}
        </form>
        <DialogFooter className="-mx-6 -mb-6 px-6">
          <DialogClose render={<Button variant="outline" className="h-9 font-normal" />}>{t("common.cancel")}</DialogClose>
          <Button type="submit" form="add-website" className="h-9 font-normal">
            {t("websitesPage.add")}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
